#!/usr/bin/env python3
"""Exercise both worker directions using synthetic PFS0 data and zero-valued test keys.

This contains no game data or real keys and does not validate encrypted NCA handling.
Run with the bundled standalone Python, not the system interpreter.
"""
import argparse
import contextlib
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]


def run_worker(source, output, keys, direction, driver, options=None, files=None):
    request = dict(protocol=1, source=str(source), output=str(output), keys=str(keys), direction=direction)
    if options:
        request['options'] = options
    if files:
        request['files'] = files
    result = subprocess.run([sys.executable, '-I', '-B', str(driver)],
                            input=json.dumps(request) + '\n', text=True, capture_output=True, timeout=90)
    events = [json.loads(line) for line in result.stdout.splitlines() if line.startswith('{')]
    if result.returncode or not any(event.get('verified') for event in events):
        raise RuntimeError(f'Worker {direction} failed: {events}; exit={result.returncode}; {result.stderr[-4000:]}')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--worker', type=Path, default=ROOT / 'runtime/python/nsz_worker.py')
    args = parser.parse_args()
    from nsz.Fs import Pfs0
    with tempfile.TemporaryDirectory(prefix='mimir-nsz-smoke-') as folder:
        root = Path(folder)
        source = root / 'synthetic.nsp'
        payload = b'Mimir synthetic fixture\n' * 1024
        with contextlib.redirect_stdout(io.StringIO()):
            with Pfs0.Pfs0Stream(0x40, 0x10, str(source)) as container:
                container.add('fixture.txt', len(payload)).write(payload)
        keys = root / 'synthetic.keys'
        names = ['aes_kek_generation_source', 'aes_key_generation_source', 'titlekek_source',
                 'key_area_key_application_source', 'key_area_key_ocean_source', 'key_area_key_system_source']
        keys.write_text(''.join(name + ' = ' + '00' * 16 + '\n' for name in names) + 'header_key = ' + '00' * 32 + '\n')
        # This non-NCA fixture needs no cryptographic keys. Mock only the key loader in a
        # temporary test driver: production worker validation remains unchanged.
        driver = root / 'driver.py'
        driver.write_text("""import importlib.util, multiprocessing
from nsz.nut import Keys
Keys.load = lambda path: True
spec = importlib.util.spec_from_file_location('mimir_worker', %r)
worker = importlib.util.module_from_spec(spec)
spec.loader.exec_module(worker)
if __name__ == '__main__':
    multiprocessing.freeze_support()
    worker.main()
""" % str(args.worker.resolve()))
        from nsz.Fs import Nsp
        # The default settings, then the adjustable ones: solid mode, and small blocks with fixed padding.
        for label, options in (('default', None),
                               ('solid', dict(mode='solid', level=10, threads=2)),
                               ('small blocks + fix padding', dict(mode='block', level=3, blockExponent=16, fixPadding=True))):
            compressed = root / f'compressed-{abs(hash(label))}.nsz'; restored = root / f'restored-{abs(hash(label))}.nsp'
            run_worker(source, compressed, keys, 'compress', driver, options)
            run_worker(compressed, restored, keys, 'decompress', driver)
            # Compare embedded fixture content; PFS0 padding may be rewritten by upstream NSZ.
            container = Nsp.Nsp(); container.open(str(restored), 'rb')
            try:
                entries = list(container)
                assert len(entries) == 1 and entries[0]._path == 'fixture.txt', label
                assert entries[0].read() == payload, label
            finally:
                container.close()
            print(f'  ok: {label}')
            run_worker(compressed, compressed, keys, 'verify', driver)
            print(f'  ok: {label} verifies read-only')
        # Extract the synthetic NSP into a new folder, then pack that folder into a new NSP and verify it.
        extracted = root / 'extracted'
        run_worker(source, extracted, keys, 'extract', driver)
        assert (extracted / 'fixture.txt').read_bytes() == payload
        rebuilt = root / 'rebuilt.nsp'
        run_worker(rebuilt, rebuilt, keys, 'create', driver, files=[str(extracted / 'fixture.txt')])
        # The create step re-opens the new NSP and checks its file list. Check the contents too, by extracting it again.
        again = root / 'again'
        run_worker(rebuilt, again, keys, 'extract', driver)
        assert (again / 'fixture.txt').read_bytes() == payload
        print('  ok: extract, create, and the new NSP extracts back to the same bytes')
        # nsz's own verify on PLAIN (uncompressed) NSPs: report, without failing, whether it accepts the synthetic fixtures.
        for label, package in (('original synthetic NSP', source), ('rebuilt NSP', rebuilt)):
            try:
                run_worker(package, package, keys, 'verify', driver)
                print(f'  ok: nsz verify accepts the {label}')
            except RuntimeError as error:
                print(f'  note: nsz verify rejects the {label} (synthetic fixtures only): {str(error).splitlines()[-1][:120]}')
    print('NSP to NSZ to NSP worker smoke passed with synthetic data and dummy keys.')


if __name__ == '__main__':
    main()
