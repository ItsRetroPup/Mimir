import hashlib
import importlib.util
from pathlib import Path
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('combine_release', ROOT / 'scripts/combine-release.py')
combine_release = importlib.util.module_from_spec(spec); spec.loader.exec_module(combine_release)


class CombineReleaseTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory(); self.addCleanup(folder.cleanup)
        self.builds = Path(folder.name) / 'files'; self.output = Path(folder.name) / 'release'

    def build(self, name, files, sums=True):
        folder = self.builds / name; folder.mkdir(parents=True)
        for file_name, contents in files.items():
            (folder / file_name).write_bytes(contents)
        if sums:
            (folder / 'SHA256SUMS').write_text(''.join(f'{hashlib.sha256(data).hexdigest()}  {file}\n' for file, data in files.items()))
        return folder

    def test_one_list_covers_every_platform(self):
        self.build('android-apk', {'Mimir.v1.apk': b'apk'}, sums=False)
        self.build('desktop-linux-x64', {'Mimir-linux.deb': b'deb', 'NOTICES.md': b'same'})
        self.build('desktop-windows-x64', {'Mimir-windows.msi': b'msi', 'NOTICES.md': b'same'})
        combine_release.combine(self.builds, self.output)
        listed = dict(reversed(line.split('  ')) for line in (self.output / 'SHA256SUMS').read_text().splitlines())
        self.assertEqual({'Mimir.v1.apk', 'Mimir-linux.deb', 'Mimir-windows.msi', 'NOTICES.md'}, set(listed))
        for name, digest in listed.items():
            self.assertEqual(digest, hashlib.sha256((self.output / name).read_bytes()).hexdigest())

    def test_different_files_with_one_name_stop_the_release(self):
        self.build('desktop-linux-x64', {'chdman.tar.gz': b'linux'}); self.build('desktop-windows-x64', {'chdman.tar.gz': b'windows'})
        with self.assertRaisesRegex(SystemExit, 'chdman.tar.gz'):
            combine_release.combine(self.builds, self.output)

    def test_a_damaged_or_missing_file_stops_the_release(self):
        folder = self.build('desktop-linux-x64', {'a.deb': b'good', 'b.tar.gz': b'good'})
        (folder / 'a.deb').write_bytes(b'bad'); (folder / 'b.tar.gz').unlink()
        with self.assertRaisesRegex(SystemExit, 'a.deb, b.tar.gz'):
            combine_release.combine(self.builds, self.output)


if __name__ == '__main__':
    unittest.main()
