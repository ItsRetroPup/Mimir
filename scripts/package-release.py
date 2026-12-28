#!/usr/bin/env python3
"""Create local release artifacts; never uploads or publishes a GitHub release."""
import argparse
import hashlib
import importlib.util
import os
from pathlib import Path
import platform
import plistlib
import shutil
import subprocess
import sys
import tarfile

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location('bundle', ROOT / 'scripts/bundle-runtime.py')
bundle = importlib.util.module_from_spec(spec); spec.loader.exec_module(bundle)
VERSION = next(line.split('=', 1)[1].strip() for line in (ROOT / 'gradle.properties').read_text().splitlines()
                if line.startswith('mimirVersion='))  # one version for Android and Desktop


def run(command, **kwargs):
    subprocess.run([str(x) for x in command], cwd=ROOT, check=True, **kwargs)


def require_env(*names):
    missing = [name for name in names if not os.environ.get(name)]
    if missing:
        raise SystemExit('Stable release requires: ' + ', '.join(missing) + '. Use --preview for an unsigned local build.')


def is_macho(path):
    try:
        with path.open('rb') as stream:
            return stream.read(4) in [bytes.fromhex(value) for value in ('feedface', 'feedfacf', 'cefaedfe', 'cffaedfe', 'cafebabe', 'bebafeca')]
    except OSError:
        return False


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--preview', action='store_true')
    args = parser.parse_args()
    system = platform.system(); target = bundle.host()
    if not args.preview:
        if system == 'Darwin':
            require_env('MIMIR_MAC_IDENTITY', 'MIMIR_NOTARY_PROFILE')
        elif system == 'Windows':
            # Certificate is installed in the signing user's certificate store.
            require_env('MIMIR_WINDOWS_CERT_SHA1', 'MIMIR_TIMESTAMP_URL')
    source_dir = ROOT / 'build/corresponding-source'
    if not args.preview:
        # Only the tools this platform ships: Windows has no DolphinTool yet, so it has no Dolphin source either.
        lock_names = {'chdman': 'chdman', 'dolphin-tool': 'dolphin', 'azahar-compress': 'azahar'}
        missing = [name for name in (lock_names[tool] for tool in bundle.tools_for(target)) if not
                   (source_dir / f'{name}-{bundle.LOCK[name]["revision"]}.tar.gz').is_file()]
        if missing:
            raise SystemExit('Missing corresponding-source archives: ' + ', '.join(missing))
    run(['python' if system == 'Windows' else 'python3', 'scripts/check-runtime.py'])
    gradle = ROOT / ('gradlew.bat' if system == 'Windows' else 'gradlew')
    run([gradle, ':core:test', ':desktop:test', ':desktop:createDistributable'])
    output = ROOT / 'build/release'; output.mkdir(parents=True, exist_ok=True)
    app_base = ROOT / 'desktop/build/compose/binaries/main/app'
    tool_name = 'chdman.exe' if system == 'Windows' else 'chdman'
    packaged_runtime = next((path.parent for path in app_base.rglob('manifest.json')
                             if (path.parent / 'bin' / tool_name).is_file()), None)
    if packaged_runtime is None:
        raise SystemExit('Packaged converter runtime is missing')
    run([sys.executable, 'scripts/check-runtime.py', '--root', packaged_runtime, '--smoke'])
    if system == 'Darwin':
        app = app_base / 'Mimir.app'
        if not args.preview:
            identity = os.environ['MIMIR_MAC_IDENTITY']
            entitlements = ROOT / 'build/mac-entitlements.plist'
            entitlements.write_bytes(plistlib.dumps({'com.apple.security.cs.allow-jit': True,
                'com.apple.security.cs.allow-unsigned-executable-memory': True,
                'com.apple.security.cs.disable-library-validation': True}))
            # Sign nested binaries first, then hash those exact bytes, then seal the app.
            for binary in sorted(app.rglob('*'), key=lambda p: len(p.parts), reverse=True):
                if binary.is_file() and not binary.is_symlink() and is_macho(binary):
                    run(['codesign', '--force', '--timestamp', '--options', 'runtime', '--entitlements', entitlements, '--sign', identity, binary])
            manifests = list(app.rglob('manifest.json'))
            resources = next((p.parent for p in manifests if p.parent.joinpath('bin/chdman').is_file()), None)
            if resources is None:
                raise SystemExit('Packaged converter resources are missing')
            bundle.write_manifest(resources, target)
            run(['codesign', '--force', '--timestamp', '--options', 'runtime', '--entitlements', entitlements, '--sign', identity, app])
            run(['codesign', '--verify', '--deep', '--strict', app])
        dmg = output / f'Mimir-{VERSION}-{target}.dmg'
        run(['hdiutil', 'create', '-volname', 'Mimir', '-srcfolder', app, '-ov', '-format', 'UDZO', dmg])
        if not args.preview:
            run(['codesign', '--timestamp', '--sign', os.environ['MIMIR_MAC_IDENTITY'], dmg])
            # Read credentials from Keychain; passwords never enter this process's arguments.
            run(['xcrun', 'notarytool', 'submit', dmg, '--keychain-profile', os.environ['MIMIR_NOTARY_PROFILE'], '--wait'])
            run(['xcrun', 'stapler', 'staple', dmg]); run(['xcrun', 'stapler', 'validate', dmg])
    elif system == 'Windows':
        run([gradle, ':desktop:packageMsi'])
        for source in (ROOT / 'desktop/build/compose/binaries/main/msi').glob('*.msi'):
            target_file = output / f'Mimir-{VERSION}-{target}.msi'; shutil.copy2(source, target_file)
            if not args.preview:
                run(['signtool', 'sign', '/sha1', os.environ['MIMIR_WINDOWS_CERT_SHA1'], '/fd', 'SHA256',
                     '/tr', os.environ['MIMIR_TIMESTAMP_URL'], '/td', 'SHA256', target_file])
                run(['signtool', 'verify', '/pa', target_file])
    else:
        run([gradle, ':desktop:packageDeb'])
        for source in (ROOT / 'desktop/build/compose/binaries/main/deb').glob('*.deb'):
            shutil.copy2(source, output / f'Mimir-{VERSION}-{target}.deb')
        with tarfile.open(output / f'Mimir-{VERSION}-{target}.tar.gz', 'w:gz') as tar:
            tar.add(app_base / 'Mimir', arcname='Mimir')
    # Each platform packs its own copy of the sources, so the name says which. It must not start with "Mimir-":
    # the update check looks for that when it picks an installer.
    for source in source_dir.glob('*.tar.gz'):
        shutil.copy2(source, output / f'source-{target}-{source.name}')
    # The same line endings everywhere, so this file is identical in every platform's build.
    notices = (ROOT / 'THIRD_PARTY_NOTICES.md').read_text(encoding='utf-8')
    (output / 'THIRD_PARTY_NOTICES.md').write_text(notices, encoding='utf-8', newline='\n')
    hashes = []
    for artifact in sorted(output.iterdir()):
        if artifact.is_file() and artifact.name != 'SHA256SUMS':
            hashes.append(f'{bundle.sha(artifact)}  {artifact.name}')
    (output / 'SHA256SUMS').write_text('\n'.join(hashes) + '\n', encoding='utf-8', newline='\n')
    print(f'{"Unsigned preview" if args.preview else "Signed release candidate"} artifacts: {output}')
    print('Run installed conversion fixtures on this target before publishing. No release has been uploaded.')


if __name__ == '__main__':
    main()
