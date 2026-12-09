import importlib.util
from pathlib import Path
import tempfile
import unittest
import zipfile

root = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('install', root/'scripts/install-apk.py')
install = importlib.util.module_from_spec(spec)
spec.loader.exec_module(install)


class InstallerTests(unittest.TestCase):
    def test_artifact_is_not_apk(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)/'renamed.apk'
            with zipfile.ZipFile(p, 'w') as z: z.writestr('app.apk', b'not extracted')
            with self.assertRaisesRegex(ValueError, 'Extract'): install.check_apk(p)

    def test_basic_apk_structure(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)/'app.apk'
            with zipfile.ZipFile(p, 'w') as z:
                z.writestr('AndroidManifest.xml', b'manifest')
                z.writestr('classes.dex', b'dex')
            install.check_apk(p)  # structure only, deliberately not signature verification

    def test_non_destructive_command(self):
        self.assertEqual(install.install_command('adb', 'device', Path('app.apk')),
                         ['adb', '-s', 'device', 'install', '--no-streaming', '-r', 'app.apk'])

    def test_device_failure_codes(self):
        for code in install.HINTS:
            self.assertEqual(install.failure_code('Failure ['+code+': details]'), code)
        self.assertIsNone(install.failure_code('adb: device offline'))


if __name__ == '__main__': unittest.main()
