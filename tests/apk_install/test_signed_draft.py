"""Source-only checks for the public APK build and its optional release draft."""
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from test_release import script

handoff = script("signed-draft")
release = handoff.RELEASE


class SignedDraft(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.commit = "a" * 40
        self.pin = (release["ROOT"] / ".github/signing-certificate.sha256").read_text().strip()
        self.artifacts = self.root / "apk"
        self.artifacts.mkdir()
        self.record = self.root / "record"
        self.record.mkdir()
        self.data = b"synthetic release fixture"
        self.sha = hashlib.sha256(self.data).hexdigest()
        (self.artifacts / "download").write_bytes(self.data)
        self.name = "Jerkgram-universal-aaaaaaaa.apk"
        props = (release["ROOT"] / "gradle.properties").read_text()
        version = release["required"](r"^APP_VERSION_NAME=([0-9.]+)$", props)
        code = int(release["required"](r"^APP_VERSION_CODE=(\d+)$", props))
        fixture = dict(package="com.jerkgram.android", certificateSha256=self.pin, sha256=self.sha,
                       bytes=len(self.data), abis=sorted(release["ABIS"]), minSdk=23, versionName=version,
                       versionCode=code * 10 + 9, baselineCompared=False, deviceInstallationTested=False)
        self.info, self.notes = release["release_data"](
            release["INFO"].read_text(), props, (release["ROOT"] / "CHANGELOG.md").read_text(),
            fixture, self.pin, self.commit, self.name, self.sha, len(self.data))
        (self.record / "build-info.json").write_text(json.dumps(self.info))

    def files(self):
        return handoff.verified_files(self.artifacts, self.record, self.commit, self.sha)

    def test_build_first(self):
        workflow = (release["ROOT"] / ".github/workflows/build-apk.yml").read_text()
        self.assertIn("workflow_dispatch:", workflow)
        self.assertNotIn("route=verify", workflow)
        self.assertNotIn("signed_upload:", workflow)
        self.assertNotIn("signed-draft.py download", workflow)
        self.assertIn("secrets.JG_BUILD_CONFIG", workflow)
        self.assertLess(workflow.index("bash scripts/build-apk.sh"), workflow.index("scripts/signed-draft.py"))
        self.assertIn("needs: apk", workflow)
        self.assertIn("artifact-ids: ${{ needs.apk.outputs.apk_id }}", workflow)

    def test_digest_and_binding(self):
        for key, wrong in (("commit", "e" * 40), ("certificateSha256", "d" * 64),
                           ("apk", "../wrong.apk"), ("apk", "../\n" + self.name),
                           ("tag", "stale"), ("bytes", 12)):
            (self.record / "build-info.json").write_text(json.dumps(dict(self.info, **{key: wrong})))
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.files()
        (self.record / "build-info.json").write_text(json.dumps(self.info))
        (self.artifacts / "download").write_bytes(b"replaced")
        with self.assertRaises(ValueError):
            self.files()

    def test_create_and_reuse_empty_draft(self):
        info, notes, files = self.files()
        self.assertEqual(len(files), 4)
        self.assertEqual(files[0].read_bytes(), self.data)
        self.assertIn(self.sha, files[1].read_text())
        for new in (False, True):
            draft = dict(id=17, tag_name=info["tag"], target_commitish="b" * 40, draft=True,
                         body="Maintainer edits", assets=[], html_url="draft-url")
            releases = [] if new else [draft]

            def api(path, method="GET", **fields):
                if path.startswith("git/matching-refs"):
                    return []
                if method == "GET":
                    return releases
                if method == "POST":
                    self.assertTrue(fields["draft"])
                    releases.append(draft)
                else:
                    self.assertEqual(method, "PATCH")
                    self.assertNotIn("draft", fields)
                draft.update(fields)
                return draft

            def upload(cmd, check):
                self.assertEqual(cmd[:3], ["gh", "release", "upload"])
                self.assertTrue(check)
                self.assertEqual(draft["target_commitish"], self.commit)
                for p in files:
                    self.assertIn(p, cmd)
                    draft["assets"].append(dict(name=p.name, digest="sha256:" + handoff.digest(p), state="uploaded"))

            with patch.object(handoff, "api", side_effect=api), \
                    patch.object(handoff.subprocess, "run", side_effect=upload) as run:
                self.assertEqual(handoff.attach(info, notes, files), "draft-url")
                original = draft["body"]
                self.assertIn("Maintainer edits", original)
                self.assertIn(self.sha, original)
                handoff.attach(info, notes, files)
                self.assertEqual(draft["body"], original)
                self.assertEqual(run.call_count, 1)
                draft["assets"][0]["digest"] = "sha256:" + "f" * 64
                with self.assertRaises(ValueError):
                    handoff.attach(info, notes, files)
                self.assertEqual(run.call_count, 1)

    def test_conflicts(self):
        draft = dict(target_commitish=self.commit, assets=[dict(name="another.apk")])
        with self.assertRaises(ValueError):
            handoff.missing_files(draft, self.commit, {})
        with self.assertRaises(ValueError):
            handoff.missing_files(draft, "e" * 40, {})
        ref = "refs/tags/" + self.info["tag"]
        with patch.object(handoff, "api", side_effect=[[dict(ref=ref + "0")], []]):
            self.assertIsNone(handoff.find_draft(self.info["tag"]))
        with patch.object(handoff, "api", return_value=[dict(ref=ref)]), self.assertRaises(ValueError):
            handoff.find_draft(self.info["tag"])
        with patch.object(handoff, "api", side_effect=[[], [dict(tag_name=self.info["tag"], draft=False)]]), \
                self.assertRaises(ValueError):
            handoff.find_draft(self.info["tag"])


if __name__ == "__main__":
    unittest.main()
