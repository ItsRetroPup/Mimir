#!/usr/bin/env python3
"""Fail early for incomplete, mismatched, or damaged runtime bundles."""
import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location('bundle', ROOT / 'scripts/bundle-runtime.py')
bundle = importlib.util.module_from_spec(spec); spec.loader.exec_module(bundle)
target = bundle.host()
parser = argparse.ArgumentParser()
parser.add_argument('--root', type=Path, default=ROOT / 'runtime/bundles' / target)
parser.add_argument('--smoke', action='store_true')
args = parser.parse_args()
root = args.root.resolve()
manifest = json.loads((root / 'manifest.json').read_text())
assert manifest['platform'] == target
for relative, expected in manifest['files'].items():
    path = root / relative
    assert path.resolve().is_relative_to(root.resolve())
    assert not path.is_symlink() and bundle.sha(path) == expected, relative
suffix = '.exe' if target.startswith('windows') else ''
for name in bundle.tools_for(target):
    binary = root / 'bin' / (name + suffix)
    assert binary.is_file()
    # Help exit codes vary; execution and a non-empty help response are required.
    result = subprocess.run([str(binary), '--help'], capture_output=True, timeout=30)
    assert result.returncode >= 0 and result.stdout + result.stderr, f'{name} could not start (exit code {result.returncode:#x})'
python = root / ('python/python.exe' if suffix else 'python/bin/python3')
subprocess.run([str(python), '-I', '-B', '-c', 'import nsz, zstandard, Crypto; from nsz.BlockCompressor import blockCompress'], check=True)
print(f'{target}: manifest, native executable startup, and Python imports passed. Conversion fixtures still required before release.')

if args.smoke:
    subprocess.run([str(python), '-I', '-B', str(ROOT / 'scripts/smoke-nsz.py'), '--worker', str(root / 'worker/nsz_worker.py')], check=True)
