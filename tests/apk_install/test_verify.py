import importlib.util
from pathlib import Path
import struct
import unittest

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('verify_apk', ROOT / 'scripts/verify-apk.py')
verify = importlib.util.module_from_spec(spec)
spec.loader.exec_module(verify)


def elf(align=16384, offset=16384, address=32768):
    data = bytearray(120)
    data[:6] = b'\x7fELF\x02\x01'
    struct.pack_into('<Q', data, 32, 64)
    struct.pack_into('<HH', data, 54, 56, 1)
    struct.pack_into('<IIQQQQQQ', data, 64, 1, 5, offset, address, 0, 0, 0, align)
    return data


class InstallVerification(unittest.TestCase):
    def test_manifest(self):
        data = verify.metadata("package: name='com.jerkgram.android' versionCode='72379' versionName='13.1.1' platformBuildVersionName='16'\nsdkVersion:'23'\n")
        self.assertEqual(data['versionCode'], 72379)
        self.assertEqual(data['minSdk'], 23)
        with self.assertRaises(ValueError):
            verify.metadata('bad package')

    def test_update(self):
        old = dict(package='com.jerkgram.android', versionCode=72379)
        for version in [72379, 72389]:
            verify.check_update(dict(old, versionCode=version), old, 'same', 'same')
        with self.assertRaisesRegex(ValueError, 'downgrade'):
            verify.check_update(dict(old, versionCode=72369), old, 'same', 'same')
        with self.assertRaisesRegex(ValueError, 'certificate'):
            verify.check_update(old, old, 'different', 'same')
        with self.assertRaisesRegex(ValueError, 'package'):
            verify.check_update(dict(old, package='com.jerkgram.android.web'), old, 'same', 'same')

    def test_16k(self):
        verify.check_elf_16k(elf(), 'lib.so')
        verify.check_elf_16k(elf(65536), 'lib.so')
        for data in [elf(4096), elf(offset=4096), elf(24576), b'not ELF', elf()[:100]]:
            with self.assertRaises(ValueError):
                verify.check_elf_16k(data, 'lib.so')

    def test_empty_headers(self):
        data = elf()
        struct.pack_into('<H', data, 56, 0)
        with self.assertRaises(ValueError):
            verify.check_elf_16k(data, 'lib.so')


if __name__ == '__main__':
    unittest.main()
