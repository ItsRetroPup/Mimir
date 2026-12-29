#!/usr/bin/env python3
"""Gather every platform's release files into one folder with one SHA256SUMS. Never uploads anything.

Usage: combine-release.py DOWNLOADED OUTPUT

DOWNLOADED holds one folder per build (android-apk, desktop-linux-x64, ...). A folder that brings its own
SHA256SUMS is checked against it first, so a file damaged on the way here stops the release. Two builds may share
a file name only when the files are identical; otherwise one would silently replace the other.
"""
import hashlib
from pathlib import Path
import shutil
import sys

SUMS = 'SHA256SUMS'


def sha(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def combine(downloaded, output):
    folders = sorted(path for path in downloaded.iterdir() if path.is_dir())
    if not folders:
        raise SystemExit(f'No builds found in {downloaded}')
    output.mkdir(parents=True)  # fails if it exists, so files from an earlier run never slip in
    hashes = {}
    for folder in folders:
        actual = {path.name: sha(path) for path in sorted(folder.iterdir()) if path.name != SUMS}
        if not actual:
            raise SystemExit(f'{folder.name} is empty')
        if (folder / SUMS).is_file():
            lines = (folder / SUMS).read_text(encoding='utf-8').splitlines()
            expected = {name: digest for digest, name in (line.split('  ', 1) for line in lines if line)}
            if expected != actual:
                wrong = sorted(name for name in expected.keys() | actual.keys() if expected.get(name) != actual.get(name))
                raise SystemExit(f'{folder.name} does not match its {SUMS}: ' + ', '.join(wrong))
        for name, digest in actual.items():
            if name in hashes:
                if hashes[name] != digest:
                    raise SystemExit(f'Two builds made different files called {name}')
                continue
            hashes[name] = digest
            shutil.copy2(folder / name, output / name)
    (output / SUMS).write_text(''.join(f'{hashes[name]}  {name}\n' for name in sorted(hashes)), encoding='utf-8', newline='\n')
    return hashes


if __name__ == '__main__':
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    for file_name in sorted(combine(Path(sys.argv[1]), Path(sys.argv[2]))):
        print(file_name)
