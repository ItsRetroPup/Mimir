import contextlib
import importlib.util
import io
import json
from pathlib import Path
import sys
import struct
import types
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('nsz_worker', ROOT / 'runtime/python/nsz_worker.py')
worker = importlib.util.module_from_spec(spec); spec.loader.exec_module(worker)


class CompressionOptionsTest(unittest.TestCase):
    def test_defaults_match_previous_fixed_settings(self):
        options = worker.compression_options({})
        self.assertEqual(('block', 18, 20, False, False), (options['mode'], options['level'], options['block_exponent'], options['long_distance'], options['fix_padding']))

    def test_out_of_range_values_fall_back_to_safe_defaults(self):
        options = worker.compression_options({'options': {'level': 99, 'mode': 'weird', 'blockExponent': 3, 'threads': -4, 'longDistance': 'yes'}})
        self.assertEqual(('block', 18, 20, False), (options['mode'], options['level'], options['block_exponent'], options['long_distance']))
        self.assertGreaterEqual(options['threads'], 1)

    def test_valid_values_pass_through(self):
        options = worker.compression_options({'options': {'level': 10, 'mode': 'solid', 'blockExponent': 24, 'threads': 3, 'longDistance': True, 'fixPadding': True}})
        self.assertEqual(('solid', 10, 24, 3, True, True), (options['mode'], options['level'], options['block_exponent'], options['threads'], options['long_distance'], options['fix_padding']))


class FakeMember:
    def __init__(self, name, data):
        self._path, self._data, self.size, self._pos = name, data, len(data), 0
    def rewind(self): self._pos = 0
    def read(self, n):
        chunk = self._data[self._pos:self._pos + n]; self._pos += len(chunk); return chunk


class SafeExtractTest(unittest.TestCase):
    def test_extracts_plain_files_and_reports_progress(self):
        import tempfile
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory) / 'game'; seen = []
            worker.unpack_safely([FakeMember('a.tik', b'1234'), FakeMember('b.nca', b'x' * 10)], out, seen.append)
            self.assertEqual(b'1234', (out / 'a.tik').read_bytes()); self.assertEqual(10, (out / 'b.nca').stat().st_size)
            self.assertEqual(1.0, seen[-1])

    def test_rejects_names_that_could_escape_the_folder_before_writing_anything(self):
        import tempfile
        for bad in ('../evil', '/etc/passwd', 'sub/file', 'a\\b', '..', '', 'x\x00y'):
            with tempfile.TemporaryDirectory() as directory:
                out = Path(directory) / 'game'
                with self.assertRaises(worker.WorkerError, msg=repr(bad)):
                    worker.unpack_safely([FakeMember('ok.txt', b'1'), FakeMember(bad, b'2')], out)
                self.assertFalse(out.exists(), repr(bad))
                self.assertEqual([], [p.name for p in Path(directory).iterdir()])

    def test_never_overwrites_an_existing_folder_or_accepts_duplicate_names(self):
        import tempfile
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory) / 'game'; out.mkdir()
            with self.assertRaisesRegex(worker.WorkerError, 'already exists'):
                worker.unpack_safely([FakeMember('a', b'1')], out)
            with self.assertRaisesRegex(worker.WorkerError, 'duplicate'):
                worker.unpack_safely([FakeMember('A.txt', b'1'), FakeMember('a.TXT', b'2')], Path(directory) / 'other')

    def test_create_rejects_bad_input_lists(self):
        for files in (None, [], [1], ['x'] * 300):
            with self.assertRaises(worker.WorkerError):
                worker.create_only({'output': 'out.nsp', 'files': files})


class VerifyOnlyTest(unittest.TestCase):
    def test_rejects_other_file_types_and_missing_keys_before_touching_anything(self):
        import tempfile
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            keys = root / 'k.keys'; keys.write_text('x')
            rom = root / 'game.xci'; rom.write_bytes(b'fixture')
            with self.assertRaisesRegex(worker.WorkerError, 'Only NSP and NSZ'):
                worker.verify_only({'source': str(rom), 'keys': str(keys)})
            nsp = root / 'game.nsp'; nsp.write_bytes(b'fixture')
            with self.assertRaisesRegex(worker.WorkerError, 'Import prod.keys'):
                worker.verify_only({'source': str(nsp), 'keys': str(root / 'missing.keys')})
            self.assertEqual(['game.nsp', 'game.xci', 'k.keys'], sorted(p.name for p in root.iterdir()))

    def test_convert_routes_the_verify_direction_without_an_output_path(self):
        called = []
        with patch.object(worker, 'verify_only', lambda request: called.append(request)):
            worker.convert({'direction': 'verify', 'source': 'a.nsp', 'keys': 'k'})
        self.assertEqual(1, len(called))


class WorkerProtocolTest(unittest.TestCase):
    def test_rejects_unknown_protocol_before_loading_keys(self):
        with patch.object(sys, 'stdin', io.StringIO('{"protocol": 99}\n')):
            with self.assertRaisesRegex(ValueError, 'Unsupported worker protocol'):
                worker.main()

    def test_diagnostics_do_not_expose_key_material(self):
        secret = 'secret-key-value-DO-NOT-LOG'
        protocol = io.StringIO(); diagnostics = io.StringIO()
        def fake_convert(request):
            print(secret)
            print(secret, file=sys.stderr)
        with patch.object(worker, 'convert', fake_convert), patch.object(sys, 'stdin', io.StringIO('{"protocol":1}\n')), patch.object(sys, '__stdout__', protocol), contextlib.redirect_stderr(diagnostics):
            worker.main()
        self.assertNotIn(secret, protocol.getvalue() + diagnostics.getvalue())
        event = json.loads(protocol.getvalue())
        self.assertEqual('completed', event['event']); self.assertTrue(event['verified'])

    def test_progress_is_bounded_and_machine_readable(self):
        output = io.StringIO()
        with patch.object(sys, '__stdout__', output):
            status = worker.Status(); status[0] = [200, 0, 100]
        event = json.loads(output.getvalue())
        self.assertEqual(1.0, event['value']); self.assertEqual(1, event['protocol'])

    def test_invalid_imported_keys_do_not_fall_back_to_other_files(self):
        import tempfile
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / 'synthetic.nsp'; source.write_bytes(b'fixture')
            keys = root / 'synthetic.keys'; keys.write_text('not real keys')
            loaded = []
            fake_keys = types.SimpleNamespace(load=lambda path: loaded.append(path) or False,
                load_default=lambda *args: self.fail('Must not search other key files'))
            nut = types.ModuleType('nsz.nut'); nut.Keys = fake_keys
            with patch.dict(sys.modules, {'nsz': types.ModuleType('nsz'), 'nsz.nut': nut}), self.assertRaisesRegex(worker.WorkerError, 'Unable to load'):
                worker.convert(dict(source=str(source), output=str(root / 'output.nsz'), keys=str(keys), direction='compress'))
            self.assertEqual([str(keys)], loaded)

    def nsz_container(self, entry):
        class Container:
            open = staticmethod(lambda *args: None)
            close = staticmethod(lambda: None)
            getFirstFileOffset = staticmethod(lambda: 64)
            def __iter__(self):
                return iter([entry])
        fs = types.ModuleType('nsz.Fs')
        fs.Nsp = types.SimpleNamespace(Nsp=Container)
        return patch.dict(sys.modules, {'nsz': types.ModuleType('nsz'), 'nsz.Fs': fs})

    def test_ncz_size_preflight_uses_uncompressed_section_extents(self):
        entry = io.BytesIO(bytes(0x4000) + b'NCZSECTN' + struct.pack('<Q', 1) + struct.pack('<QQ', 0x4000, 0x8000) + bytes(48))
        entry._path = 'synthetic.ncz'
        with self.nsz_container(entry):
            self.assertEqual(64 + 0xC000, worker.decompressed_size(Path('synthetic.nsz')))

    def test_ncz_size_preflight_bounds_untrusted_section_count(self):
        entry = io.BytesIO(bytes(0x4000) + b'NCZSECTN' + struct.pack('<Q', 1000000))
        entry._path = 'synthetic.ncz'
        with self.nsz_container(entry), self.assertRaisesRegex(worker.WorkerError, 'section count'):
            worker.decompressed_size(Path('synthetic.nsz'))

    def test_missing_keys_are_rejected_without_importing_nsz(self):
        with self.assertRaisesRegex(ValueError, 'Import prod.keys'):
            worker.convert({'source': 'input.nsp', 'output': 'output.nsz', 'keys': str(ROOT / 'missing-test.keys')})


class RuntimeBuildToolsTest(unittest.TestCase):
    def test_manifest_has_content_hashes_and_platform(self):
        import tempfile
        spec = importlib.util.spec_from_file_location('bundle_runtime', ROOT / 'scripts/bundle-runtime.py')
        bundle = importlib.util.module_from_spec(spec); spec.loader.exec_module(bundle)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); (root / 'tool').write_bytes(b'binary')
            bundle.write_manifest(root, 'linux-x64')
            manifest = json.loads((root / 'manifest.json').read_text())
            self.assertEqual('linux-x64', manifest['platform'])
            self.assertEqual(bundle.sha(root / 'tool'), manifest['files']['tool'])
            self.assertNotIn('manifest.json', manifest['files'])


if __name__ == '__main__':
    unittest.main()
