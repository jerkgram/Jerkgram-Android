"""Release handoff checks using only synthetic GitHub metadata."""
import hashlib
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from test_release import script

handoff = script("signed-draft")


class SignedDraft(unittest.TestCase):
    def setUp(self):
        self.commit = "a" * 40
        self.tag = "v1.1.0-build.4"
        self.asset = dict(id=29, name="Jerkgram-universal-aaaaaaaa.apk", state="uploaded",
                          size=51, digest="sha256:" + "b" * 64)
        self.draft = dict(id=17, tag_name=self.tag, target_commitish=self.commit,
                          draft=True, body="Release notes", assets=[self.asset])

    def test_select_unpublished(self):
        self.assertEqual(handoff.candidate([self.draft], self.tag, self.commit), (self.draft, self.asset))
        for change in (dict(draft=False), dict(target_commitish="main"), dict(tag_name="other"),
                       dict(assets=[]), dict(assets=[self.asset, self.asset]),
                       dict(assets=[dict(self.asset, name="Jerkgram-universal-ccccccc.apk")]),
                       dict(assets=[dict(self.asset, state="starter")]),
                       dict(assets=[dict(self.asset, digest=None)])):
            with self.subTest(change=change), self.assertRaises(ValueError):
                handoff.candidate([dict(self.draft, **change)], self.tag, self.commit)

    def test_preserve_notes(self):
        generated = "Summary\n\n[Source](https://example.org)\n\nAPK SHA-256 abc\n"
        updated = handoff.notes_with_checks("Maintainer edits", generated)
        self.assertIn("Maintainer edits", updated)
        self.assertIn("[Source]", updated)
        self.assertEqual(updated, handoff.notes_with_checks(updated, generated))

    def test_no_upload_on_replacement(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp)
            (path / "record").mkdir()
            (path / "candidate.json").write_text(json.dumps(handoff.identity(self.draft, self.asset)))
            (path / "record/build-info.json").write_text("{}")
            with self.assertRaises(ValueError), patch.object(handoff.subprocess, "run") as call:
                handoff.update(path, self.draft, dict(self.asset, id=31), self.tag, self.commit)
            call.assert_not_called()

    def test_retry_matching_assets(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp)
            folder = path / "record"
            folder.mkdir()
            identity = handoff.identity(self.draft, self.asset)
            (path / "candidate.json").write_text(json.dumps(identity))
            info = dict(commit=self.commit, tag=self.tag, sha256=identity["digest"], apk=identity["name"])
            (folder / "build-info.json").write_text(json.dumps(info))
            (folder / "signing-certificate.sha256").write_text("a" * 64)
            (folder / "notes.md").write_text("Summary\n\n[Source](https://example.org)\n")
            (folder / (identity["name"] + ".sha256")).write_text(identity["digest"] + "  " + identity["name"] + "\n")
            for item in folder.iterdir():
                if item.suffix != ".md":
                    self.draft["assets"].append(dict(name=item.name, digest="sha256:" + hashlib.sha256(item.read_bytes()).hexdigest()))
            with patch.object(handoff, "current", return_value=(self.draft, self.asset)), \
                    patch.object(handoff, "api") as api, patch.object(handoff.subprocess, "run") as call, \
                    patch.dict(os.environ, GITHUB_STEP_SUMMARY=str(path / "summary")):
                handoff.update(path, self.draft, self.asset, self.tag, self.commit)
                call.assert_not_called()
                self.assertEqual(set(json.loads(api.call_args.kwargs["input"])), {"body"})
                self.draft["assets"][-1]["digest"] = "sha256:" + "c" * 64
                with self.assertRaises(ValueError):
                    handoff.update(path, self.draft, self.asset, self.tag, self.commit)
                self.assertEqual(api.call_count, 1)


if __name__ == "__main__":
    unittest.main()
