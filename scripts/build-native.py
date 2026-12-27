#!/usr/bin/env python3
"""Build pinned native tools on the target OS; no Android binaries are reused."""
import argparse
import json
import os
from pathlib import Path
import platform
import shutil
import subprocess
import tarfile

ROOT = Path(__file__).resolve().parents[1]
LOCK = json.loads((ROOT / 'runtime/backends.lock.json').read_text())


def run(args, cwd):
    subprocess.run([str(a) for a in args], cwd=cwd, check=True)


def checkout(name, base, resume=False):
    spec = LOCK[name]
    source = base / name
    if not source.exists():
        run(['git', 'clone', '--filter=blob:none', '--no-checkout', spec['repository'], source], ROOT)
    if resume:
        actual = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=source, text=True).strip()
        if actual != spec['revision']:
            raise SystemExit(f'Cannot resume {name}: source revision does not match the lock')
        return source
    if (source / '.git/index').exists() and subprocess.check_output(['git', 'status', '--porcelain'], cwd=source).strip():
        raise SystemExit(f'{source} has changes. Use a fresh source directory.')
    run(['git', 'checkout', '--detach', spec['revision']], source)
    run(['git', 'submodule', 'update', '--init', '--recursive', '--depth', '1'], source)
    return source


def patch_dolphin_for_mingw(source):
    """Dolphin officially supports only Visual Studio on Windows. These small source edits let MinGW compile it.
    Each edit checks that its target text exists, so a Dolphin update that changes it fails loudly."""
    def edit(relative, old, new):
        path = source / relative
        text = path.read_text(encoding='utf-8')
        if new in text:
            return
        if old not in text:
            raise SystemExit(f'Dolphin MinGW patch: {old!r} not found in {relative}')
        path.write_text(text.replace(old, new, 1), encoding='utf-8')
    # Dolphin builds with -fno-exceptions on GCC, but the bundled "watcher" library uses try/catch.
    edit('CMakeLists.txt', 'check_and_add_flag(NO_EXCEPTIONS -fno-exceptions)', '# MinGW: exceptions stay on (Mimir patch)')
    # _SH_DENYNO lives in <share.h>, which MSVC pulls in implicitly but MinGW does not.
    edit('Source/Core/Common/FileUtil.cpp', '#include <io.h>\n', '#include <io.h>\n#include <share.h>\n')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--resume', action='store_true', help='Reuse an existing pinned source checkout and incremental build')
    parser.add_argument('--only', choices=['chdman', 'dolphin', 'azahar'])
    parser.add_argument('--jobs', type=int, default=min(os.cpu_count() or 2, 6))
    parser.add_argument('--output', type=Path, default=ROOT / 'build/native')
    args = parser.parse_args()
    base = ROOT / 'runtime/sources'
    base.mkdir(parents=True, exist_ok=True)
    output = args.output.resolve(); output.mkdir(parents=True, exist_ok=True)
    suffix = '.exe' if platform.system() == 'Windows' else ''
    for name in ([args.only] if args.only else ['chdman', 'dolphin', 'azahar']):
        source = checkout(name, base, args.resume)
        build = ROOT / 'build/native-build' / name
        build.mkdir(parents=True, exist_ok=True)
        if name == 'chdman':
            # On Windows run from an MSYS2 MINGW64 environment with make/gcc/SDL2 installed.
            project = 'gmake-osx-clang' if platform.system() == 'Darwin' else 'gmake-mingw64-gcc' if suffix else 'gmake-linux'
            makefile = f'build/projects/sdl/mame/{project}/Makefile'
            run(['make', f'-j{args.jobs}', 'generate', 'TOOLS=1', 'OSD=sdl', 'USE_LIBSDL=1', 'USE_QTDEBUG=0'], source)
            # USE_QTDEBUG=0: chdman needs no debugger, and MAME's Linux build otherwise requires Qt's moc.
            run(['make', 'TOOLS=1', 'OSD=sdl', 'USE_LIBSDL=1', 'USE_QTDEBUG=0', 'REGENIE=1', 'NOWERROR=1', makefile], source)
            link_flags = ['LDFLAGS=-Wl,-dead_strip_dylibs'] if platform.system() == 'Darwin' else []
            run(['make', f'-j{args.jobs}', '-C', str(Path(makefile).parent), 'config=release64'] + link_flags + ['chdman'], source)
            binary = source / ('chdman' + suffix)
        else:
            flags = ['-DCMAKE_BUILD_TYPE=Release', '-DBUILD_SHARED_LIBS=OFF']
            if name == 'dolphin':
                flags += ['-DUSE_SYSTEM_LIBS=OFF', '-DENCODE_FRAMEDUMPS=OFF', '-DENABLE_SDL=OFF', '-DUSE_UPNP=OFF', '-DENABLE_VULKAN=OFF', '-DENABLE_LLVM=OFF', '-DENABLE_CLI_TOOL=ON', '-DENABLE_QT=OFF', '-DENABLE_NOGUI=OFF', '-DENABLE_TESTS=OFF',
                          '-DENABLE_ANALYTICS=OFF', '-DENABLE_AUTOUPDATE=OFF', '-DUSE_DISCORD_PRESENCE=OFF',
                          '-DUSE_MGBA=OFF', '-DUSE_RETRO_ACHIEVEMENTS=OFF', '-DENABLE_CUBEB=OFF']
                if platform.system() == 'Darwin':
                    flags += ['-DHAVE_PIPE2=OFF']
                if platform.system() == 'Windows':
                    # Dolphin's bundled liblzma compiles tuklib_mbstr_width.c, which calls wcwidth(); MinGW has no
                    # wcwidth and GCC 14 makes that an error. The library never calls this file, so it is not linked.
                    # Dolphin's bundled libusb only builds with Visual Studio on Windows, so use MSYS2's libusb.
                    flags += ['-DCMAKE_C_FLAGS=-Wno-error=implicit-function-declaration', '-DUSE_SYSTEM_LIBUSB=ON']
                    patch_dolphin_for_mingw(source)
                target = 'dolphin-tool'
            else:
                for patch in [ROOT / 'docs/upstream/azahar-compression-cli.patch', ROOT / 'docs/azahar-desktop-cli.patch']:
                    applied = subprocess.run(['git', 'apply', '--reverse', '--check', str(patch)], cwd=source, capture_output=True).returncode == 0
                    if not applied:
                        run(['git', 'apply', patch], source)
                flags += ['-DENABLE_COMPRESSION_CLI=ON', '-DENABLE_QT=OFF', '-DENABLE_SDL2=OFF', '-DENABLE_TESTS=OFF',
                          '-DENABLE_GDBSTUB=OFF', '-DENABLE_OPENAL=OFF', '-DENABLE_CUBEB=OFF', '-DENABLE_LIBUSB=OFF',
                          '-DENABLE_WEB_SERVICE=OFF', '-DENABLE_SCRIPTING=OFF', '-DENABLE_OPENGL=OFF', '-DENABLE_VULKAN=OFF',
                          '-DCITRA_WARNINGS_AS_ERRORS=OFF']
                target = 'azahar-compress'
            run(['cmake', '-S', source, '-B', build, '-G', 'Ninja'] + flags, ROOT)
            # Windows: keep going after a failure (-k 0) so one CI run lists every compile error, not just the first.
            keep_going = ['--', '-k', '0'] if platform.system() == 'Windows' else []
            run(['cmake', '--build', build, '--target', target, '-j', args.jobs] + keep_going, ROOT)
            executable_name = 'DolphinTool.exe' if name == 'dolphin' and suffix else target + suffix
            binaries = [p for p in build.rglob(executable_name) if p.is_file()]
            if len(binaries) != 1:
                raise SystemExit(f'Expected one {target}, found {binaries}')
            binary = binaries[0]
        shutil.copy2(binary, output / (('chdman' if name == 'chdman' else target) + suffix))
        # Preserve build-produced DLLs alongside the executable on Windows.
        if suffix:
            for dll in build.rglob('*.dll'):
                shutil.copy2(dll, output / dll.name)
        archive = ROOT / 'build/corresponding-source' / f'{name}-{LOCK[name]["revision"]}.tar.gz'
        archive.parent.mkdir(parents=True, exist_ok=True)
        def keep(info):
            if '.git' in Path(info.name).parts or any(part in {'build', '__pycache__'} for part in Path(info.name).parts):
                return None
            return info
        with tarfile.open(archive, 'w:gz') as tar:
            tar.add(source, arcname=name, filter=keep)
            tar.add(Path(__file__), arcname='mimir-build/scripts/build-native.py')
            tar.add(ROOT / 'runtime/backends.lock.json', arcname='mimir-build/runtime/backends.lock.json')
            tar.add(ROOT / 'docs/upstream', arcname='mimir-build/docs/upstream')
            tar.add(ROOT / 'docs/azahar-desktop-cli.patch', arcname='mimir-build/docs/azahar-desktop-cli.patch')
    print(f'Native tools written to {output}. Bundle their non-system shared libraries before release.')

if __name__ == '__main__':
    main()
