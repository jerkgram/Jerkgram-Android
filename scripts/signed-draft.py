#!/usr/bin/env python3
"""Attach the verified output of this dispatch without publishing the release."""
import hashlib
import json
import os
from pathlib import Path
import runpy
import shutil
import subprocess

REPO = "jerkgram/Jerkgram-Android"
RELEASE = runpy.run_path(str(Path(__file__).with_name("prepare-release.py")))
START = "<!-- verified-apk -->"
END = "<!-- /verified-apk -->"


def api(path, method="GET", **fields):
    cmd = ["gh", "api", f"repos/{REPO}/{path}", "--method", method]
    if fields:
        cmd.extend(["--input", "-"])
    return json.loads(subprocess.check_output(cmd, input=json.dumps(fields).encode() if fields else None))


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def verified_files(artifacts, record, commit, expected):
    apk, = artifacts.iterdir()
    if not apk.is_file() or apk.is_symlink() or digest(apk) != expected:
        raise ValueError("The APK does not match this workflow run.")
    info = json.loads((record / "build-info.json").read_text())
    root = RELEASE["ROOT"]
    pin = (root / ".github/signing-certificate.sha256").read_text().strip()
    checked, notes = RELEASE["release_data"](
        RELEASE["INFO"].read_text(), (root / "gradle.properties").read_text(),
        (root / "CHANGELOG.md").read_text(), info, pin, commit, info["apk"], expected, apk.stat().st_size)
    if checked != info:
        raise ValueError("The build record does not match the release source.")
    dest = record / checked["apk"]
    shutil.copyfile(apk, dest)
    checksum = dest.with_suffix(".apk.sha256")
    checksum.write_text(f"{expected}  {dest.name}\n")
    cert = record / "signing-certificate.sha256"
    cert.write_text(pin + "\n")
    return checked, notes, [dest, checksum, record / "build-info.json", cert]


def notes_with_checks(body, notes):
    body = body or ""
    if START in body or END in body:
        if body.count(START) != 1 or body.count(END) != 1 or body.index(START) > body.index(END):
            raise ValueError("Invalid generated metadata section.")
        body = body.split(START, 1)[0] + body.split(END, 1)[1]
    description, details = notes.rsplit("\n\n[Source](", 1)
    return (body.strip() or description) + "\n\n" + START + "\n[Source](" + details + END


def find_draft(tag):
    refs = api(f"git/matching-refs/tags/{tag}")
    if any(ref["ref"] == f"refs/tags/{tag}" for ref in refs):
        raise ValueError("Existing release tags cannot be moved.")
    page = 1
    while True:
        releases = api(f"releases?per_page=100&page={page}")
        matches = [r for r in releases if r["tag_name"] == tag]
        if matches:
            if len(matches) != 1 or not matches[0]["draft"]:
                raise ValueError("The release already exists or the draft is ambiguous.")
            return matches[0]
        if len(releases) < 100:
            return None
        page += 1


def missing_files(draft, commit, expected):
    assets = draft["assets"]
    if assets and draft["target_commitish"] != commit:
        raise ValueError("A different revision already has files on this draft.")
    for asset in assets:
        name = asset["name"]
        if name.lower().endswith(".apk") and name not in expected:
            raise ValueError("This draft already contains another APK.")
        if name in expected and (asset.get("digest") != expected[name] or asset["state"] != "uploaded"):
            raise ValueError(f"Existing release file differs: {name}")
    return expected.keys() - {a["name"] for a in assets}


def attach(info, notes, files):
    tag, commit = info["tag"], info["commit"]
    expected = {p.name: "sha256:" + digest(p) for p in files}
    draft = find_draft(tag)
    if draft is None:
        draft = api("releases", "POST", tag_name=tag, target_commitish=commit,
                    name=info["title"], draft=True)
    missing = missing_files(draft, commit, expected)
    if draft["target_commitish"] != commit:
        old = draft["target_commitish"]
        body = (draft.get("body") or "").replace(f"/blob/{old}/docs/", f"/blob/{commit}/docs/")
        draft = api(f"releases/{draft['id']}", "PATCH", target_commitish=commit, body=body)
    if not draft["draft"] or draft["target_commitish"] != commit:
        raise ValueError("The release draft does not point to this build.")
    if missing:
        subprocess.run(["gh", "release", "upload", tag, "--repo", REPO,
                        *(p for p in files if p.name in missing)], check=True)
    latest = find_draft(tag)
    if (not latest or latest["id"] != draft["id"] or latest["target_commitish"] != commit
            or missing_files(latest, commit, expected)):
        raise ValueError("Release files changed or failed digest verification.")
    body = notes_with_checks(latest["body"], notes)
    result = api(f"releases/{latest['id']}", "PATCH", body=body)
    return result["html_url"]


def main():
    commit = os.environ["GITHUB_SHA"]
    head = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
    if os.environ["GITHUB_REPOSITORY"] != REPO or os.environ["GITHUB_REF"] != "refs/heads/main" or head != commit:
        raise ValueError("Expected the public main checkout.")
    info, notes, files = verified_files(Path("apk"), Path("record"), commit, os.environ["APK_DIGEST"])
    url = attach(info, notes, files)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as summary:
        print(f"[Review the unpublished draft]({url})\n\nAPK SHA-256 `{info['sha256']}`", file=summary)


if __name__ == "__main__":
    main()
