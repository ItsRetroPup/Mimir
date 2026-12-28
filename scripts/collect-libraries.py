#!/usr/bin/env python3
"""Collect native-tool shared-library dependencies beside their executables."""
from pathlib import Path
import os
import platform
import re
import shutil
import subprocess
import sys

folder = Path(sys.argv[1]).resolve()
system = platform.system()
if system == 'Darwin':
    for binary in list(folder.iterdir()):
        if binary.is_file() and binary.suffix != '.dylib':
            subprocess.run(['dylibbundler', '-of', '-b', '-x', str(binary), '-d', str(folder), '-p', '@executable_path/'], check=True)
    # install_name_tool invalidates existing signatures on Apple Silicon. Preview binaries
    # need valid ad-hoc signatures; stable packaging replaces them with Developer ID signatures.
    for binary in folder.iterdir():
        if binary.is_file():
            with binary.open('rb') as stream:
                magic = stream.read(4)
            if magic in [bytes.fromhex(value) for value in ('feedface', 'feedfacf', 'cefaedfe', 'cffaedfe', 'cafebabe', 'bebafeca')]:
                subprocess.run(['codesign', '--force', '--sign', '-', str(binary)], check=True)
elif system == 'Linux':
    pending = list(folder.iterdir()); seen = set()
    while pending:
        binary = pending.pop()
        if binary.name in seen:
            continue
        seen.add(binary.name)
        output = subprocess.check_output(['ldd', str(binary)], text=True)
        if 'not found' in output:
            raise SystemExit(f'Missing library dependency:\n{output}')
        for line in output.splitlines():
            match = re.search(r'=> (/\S+)', line)
            if not match:
                continue
            source = Path(match[1])
            # The target distribution supplies glibc and its loader; bundle the rest.
            if re.match(r'lib(c|m|dl|pthread|rt|resolv|util)\.so', source.name):
                continue
            target = folder / source.name
            if not target.exists():
                shutil.copy2(source.resolve(), target); pending.append(target)
        subprocess.run(['patchelf', '--set-rpath', '$ORIGIN', str(binary)], check=True)
elif system == 'Windows':
    pending = list(folder.glob('*.exe')) + list(folder.glob('*.dll')); seen = set()
    search = [folder] + [Path(p) for p in os.environ.get('PATH', '').split(os.pathsep)] + [Path('C:/msys64/mingw64/bin')]
    objdump = shutil.which('objdump') or 'C:/msys64/mingw64/bin/objdump.exe'
    while pending:
        binary = pending.pop()
        if binary.name.lower() in seen:
            continue
        seen.add(binary.name.lower())
        output = subprocess.check_output([objdump, '-p', str(binary)], text=True)
        for name in re.findall(r'DLL Name:\s*(\S+)', output):
            found = next((p / name for p in search if (p / name).is_file()), None)
            if found and 'windows/system32' not in str(found).replace('\\', '/').lower():
                target = folder / name
                if not target.exists():
                    print(f'{binary.name} needs {name}: {found}')
                    shutil.copy2(found, target); pending.append(target)
            elif not found:
                # Normal for Windows' own virtual DLLs (api-ms-win-*); anything else here is a missing library.
                print(f'{binary.name} needs {name}: not found')
else:
    raise SystemExit(f'Unsupported OS: {system}')
