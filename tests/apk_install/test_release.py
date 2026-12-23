"""Release metadata checks using synthetic records, without building an APK."""
import importlib.util
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]


def script(name):
    spec = importlib.util.spec_from_file_location(name, ROOT / "scripts" / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


release = script("prepare-release")
verify = script("verify-apk")


class ReleaseRecord(unittest.TestCase):
    def setUp(self):
        self.commit = "a" * 40
        self.pin = (ROOT / ".github/signing-certificate.sha256").read_text().strip()
        self.source = release.INFO.read_text()
        self.props = (ROOT / "gradle.properties").read_text()
        self.changes = (ROOT / "CHANGELOG.md").read_text()
        code = int(release.required(r"^APP_VERSION_CODE=(\d+)$", self.props))
        version = release.required(r"^APP_VERSION_NAME=([0-9.]+)$", self.props)
        self.info = dict(package="com.jerkgram.android", versionCode=code * 10 + 9,
                         versionName=version, abis=sorted(release.ABIS), certificateSha256=self.pin,
                         minSdk=23, sha256="b" * 64, bytes=123, baselineCompared=False,
                         deviceInstallationTested=False, private_field="must never ship")

    def record(self, **updates):
        return release.release_data(self.source, self.props, self.changes,
                                    dict(self.info, **updates), self.pin, self.commit,
                                    "Jerkgram-universal-aaaaaaaa.apk", "b" * 64, 123)

    def test_metadata(self):
        data, notes = self.record()
        self.assertIn(self.commit, notes)
        self.assertIn(self.pin, notes)
        self.assertIn("Winter", notes)
        self.assertNotIn("private_field", data)
        self.assertEqual(data["variant"], "afatRelease")
        self.assertRegex(data["tag"], r"^v\d+\.\d+\.\d+-build\.\d+$")

    def test_wrong_input(self):
        for key, value in (("sha256", "d" * 64), ("bytes", 124), ("versionCode", 1),
                           ("package", "com.jerkgram.android.selfbuild"), ("versionName", "0"),
                           ("certificateSha256", "e" * 64), ("abis", ["arm64-v8a"])):
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.record(**{key: value})
        self.commit = "c" * 40
        with self.assertRaises(ValueError):
            self.record()

    def test_manifest(self):
        verify.check_distribution_manifest("A: android:debuggable(0x0101000f)=(type 0x12)0x0")
        for line in ("A: android:debuggable(0x0101000f)=(type 0x12)0xffffffff",
                     "A: android:testOnly(0x01010272)=(type 0x12)0x1", 'A: split="base"'):
            with self.assertRaises(ValueError):
                verify.check_distribution_manifest(line)


if __name__ == "__main__":
    unittest.main()
