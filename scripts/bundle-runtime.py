#!/usr/bin/env python3
"""Assemble a self-contained runtime from native tools and a pinned standalone Python."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import shutil
import subprocess
import tarfile
import tempfile
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
LOCK = json.loads((ROOT / 'runtime/backends.lock.json').read_text())
TRIPLES = {'windows-x64': 'x86_64-pc-windows-msvc', 'macos-x64': 'x86_64-apple-darwin',
           'macos-arm64': 'aarch64-apple-darwin', 'linux-x64': 'x86_64-unknown-linux-gnu'}


def host():
    os_name = {'Windows': 'windows', 'Darwin': 'macos', 'Linux': 'linux'}[platform.system()]
    return os_name + ('-arm64' if platform.machine().lower() in ('arm64', 'aarch64') else '-x64')


def sha(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def request(url):
    headers = {'User-Agent': 'Mimir-runtime-builder'}
    if os.environ.get('GH_TOKEN') and url.startswith('https://api.github.com/'):
        headers['Authorization'] = 'Bearer ' + os.environ['GH_TOKEN']
    return urlopen(Request(url, headers=headers), timeout=120)


def python_distribution(target, destination):
    spec = LOCK['python']
    with request(f'https://api.github.com/repos/{spec["repository"]}/releases/tags/{spec["release"]}') as response:
        release = json.load(response)
    expected = f'cpython-{spec["version"]}+{spec["release"]}-{TRIPLES[target]}-install_only.tar.gz'
    asset = next((a for a in release['assets'] if a['name'] == expected), None)
    if not asset or not asset.get('digest', '').startswith('sha256:'):
        raise SystemExit(f'Pinned Python asset or its SHA-256 is unavailable: {expected}')
    with tempfile.TemporaryDirectory() as temp:
        archive = Path(temp) / expected
        with request(asset['browser_download_url']) as response, archive.open('wb') as stream:
            shutil.copyfileobj(response, stream)
        if sha(archive) != asset['digest'].split(':', 1)[1]:
            raise SystemExit('Standalone Python checksum mismatch')
        with tarfile.open(archive) as tar:
            tar.extractall(Path(temp) / 'unpacked', filter='data')
        # Dereference standalone Python's executable aliases; runtime paths reject symbolic links.
        shutil.copytree(Path(temp) / 'unpacked/python', destination, symlinks=False)


def write_manifest(bundle, target):
    files = {}
    for path in sorted(bundle.rglob('*')):
        if path.name == 'manifest.json' or not path.is_file():
            continue
        if path.is_symlink():
            raise SystemExit(f'Runtime contains a symlink: {path}')
        files[path.relative_to(bundle).as_posix()] = sha(path)
    manifest = {'schema': 1, 'platform': target, 'files': files,
                'revisions': {name: item.get('revision', item.get('release', '')) for name, item in LOCK.items() if isinstance(item, dict)}}
    (bundle / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')


def tools_for(target):
    """Native tools in a platform's bundle. Windows has no dolphin-tool yet (Dolphin needs Visual Studio there)."""
    return ('chdman', 'azahar-compress') if target.startswith('windows') else ('chdman', 'dolphin-tool', 'azahar-compress')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--native-dir', type=Path, default=ROOT / 'build/native')
    parser.add_argument('--python-dir', type=Path, help='Use an existing relocatable Python distribution instead of downloading')
    parser.add_argument('--manifest-only', action='store_true', help='Regenerate hashes after signing native files')
    args = parser.parse_args()
    target = host()
    if target not in TRIPLES:
        raise SystemExit(f'Unsupported release target: {target}')
    bundle = ROOT / 'runtime/bundles' / target
    if args.manifest_only:
        write_manifest(bundle, target); return
    if bundle.exists():
        raise SystemExit(f'{bundle} already exists. Move it aside before rebuilding.')
    suffix = '.exe' if target.startswith('windows') else ''
    for tool in tools_for(target):
        if not (args.native_dir / (tool + suffix)).is_file():
            raise SystemExit(f'Missing native tool: {tool}. Run scripts/build-native.py first.')
    bundle.mkdir(parents=True)
    shutil.copytree(args.native_dir, bundle / 'bin', symlinks=False)
    if args.python_dir:
        shutil.copytree(args.python_dir, bundle / 'python', symlinks=False)
    else:
        python_distribution(target, bundle / 'python')
    python = bundle / ('python/python.exe' if suffix else 'python/bin/python3')
    subprocess.run([str(python), '-I', '-B', '-m', 'pip', 'install', '--disable-pip-version-check', '--no-compile',
                    '-r', str(ROOT / 'runtime/python/requirements.txt')], check=True)
    subprocess.run([str(python), '-I', '-B', '-c', 'import nsz, zstandard, Crypto; from nsz.BlockCompressor import blockCompress'], check=True)
    (bundle / 'worker').mkdir()
    shutil.copy2(ROOT / 'runtime/python/nsz_worker.py', bundle / 'worker/nsz_worker.py')
    shutil.copytree(ROOT / 'desktop/src/main/resources/licenses', bundle / 'licenses')
    shutil.copy2(ROOT / 'runtime/backends.lock.json', bundle / 'backends.lock.json')
    # Record the complete dependency set actually bundled, including transitive dependencies.
    result = subprocess.check_output([str(python), '-I', '-B', '-m', 'pip', 'freeze'], text=True)
    (bundle / 'python-requirements.resolved.txt').write_text(result)
    write_manifest(bundle, target)
    print(bundle)


if __name__ == '__main__':
    main()
