#!/usr/bin/env python3
"""Verify a maintainer's signed upload in an unpublished public release."""
import hashlib
import json
import os
from pathlib import Path
import re
import runpy
import subprocess
import sys

REPO = "jerkgram/Jerkgram-Android"
RELEASE = runpy.run_path(str(Path(__file__).with_name("prepare-release.py")))
START = "<!-- verified-apk -->"
END = "<!-- /verified-apk -->"


def api(path, *args, **kwargs):
    return subprocess.check_output(["gh", "api", f"repos/{REPO}/{path}", *args], **kwargs)


def candidate(releases, tag, commit):
    hits = [r for r in releases if r["tag_name"] == tag]
    if len(hits) != 1 or not hits[0]["draft"] or hits[0]["target_commitish"] != commit:
        raise ValueError(f"Expected an unpublished draft for {tag} targeting {commit}")
    draft = hits[0]
    apks = [a for a in draft["assets"] if a["name"].lower().endswith(".apk")]
    if len(apks) != 1:
        raise ValueError("Attach exactly one signed universal APK from the release builder and save as draft.")
    apk = apks[0]
    match = re.fullmatch(r"Jerkgram-universal-([0-9a-f]{7,40})\.apk", apk["name"])
    if not match or not commit.startswith(match[1]) or apk["state"] != "uploaded":
        raise ValueError("Use the original APK filename for this source commit.")
    if not re.fullmatch(r"sha256:[a-f0-9]{64}", apk.get("digest") or ""):
        raise ValueError("Missing GitHub asset digest.")
    return draft, apk


def current(tag, commit):
    if json.loads(api(f"git/matching-refs/tags/{tag}")):
        raise ValueError("The release tag is already in use.")
    page = 1
    while True:
        releases = json.loads(api(f"releases?per_page=100&page={page}"))
        if len(releases) < 100 or any(r["tag_name"] == tag for r in releases):
            return candidate(releases, tag, commit)
        page += 1


def identity(draft, apk):
    return dict(release=draft["id"], asset=apk["id"], name=apk["name"],
                digest=apk["digest"].split(":")[1], size=apk["size"])


def download(tmp, draft, apk):
    folder = tmp / "candidate"
    folder.mkdir()
    path = folder / apk["name"]
    with path.open("xb") as stream:
        subprocess.run(["gh", "api", f"repos/{REPO}/releases/assets/{apk['id']}",
                        "-H", "Accept: application/octet-stream"], stdout=stream, check=True)
    state = identity(draft, apk)
    with path.open("rb") as stream:
        sha = hashlib.file_digest(stream, "sha256").hexdigest()
    if sha != state["digest"] or path.stat().st_size != state["size"]:
        raise ValueError("Signed upload differs from GitHub metadata.")
    (tmp / "candidate.json").write_text(json.dumps(state))
    with open(os.environ["GITHUB_OUTPUT"], "a") as out:
        print(f"apk={path.name}\ndigest={sha}", file=out)


def notes_with_checks(body, notes):
    body = body or ""
    if START in body or END in body:
        if body.count(START) != 1 or body.count(END) != 1 or body.index(START) > body.index(END):
            raise ValueError("Invalid generated metadata section.")
        body = body.split(START, 1)[0] + body.split(END, 1)[1]
    if not body.strip():
        body = notes.split("\n\n[Source](", 1)[0]
    return body.rstrip() + "\n\n" + START + "\n[Source](" + notes.rsplit("\n\n[Source](", 1)[1] + END


def update(tmp, draft, apk, tag, commit):
    state = json.loads((tmp / "candidate.json").read_text())
    folder = tmp / "record"
    info = json.loads((folder / "build-info.json").read_text())
    if (identity(draft, apk) != state or info["commit"] != commit or info["tag"] != tag
            or info["sha256"] != state["digest"] or info["apk"] != state["name"]):
        raise ValueError("The draft or release record changed during verification.")
    checksum = folder / (apk["name"] + ".sha256")
    checksum.write_text(info["sha256"] + "  " + info["apk"] + "\n")
    files = [checksum, folder / "build-info.json", folder / "signing-certificate.sha256"]
    expected = {p.name: "sha256:" + hashlib.sha256(p.read_bytes()).hexdigest() for p in files}
    existing = {a["name"]: a.get("digest") for a in draft["assets"]}
    for name in expected.keys() & existing.keys():
        if existing[name] != expected[name]:
            raise ValueError(f"Existing release file differs: {name}")
    missing = [p for p in files if p.name not in existing]
    if missing:
        subprocess.run(["gh", "release", "upload", tag, "--repo", REPO, *missing], check=True)
    latest, uploaded = current(tag, commit)
    actual = {a["name"]: a.get("digest") for a in latest["assets"]}
    if identity(latest, uploaded) != state or not expected.items() <= actual.items():
        raise ValueError("Release files changed or failed digest verification.")
    body = notes_with_checks(latest["body"], (folder / "notes.md").read_text())
    api(f"releases/{latest['id']}", "--method", "PATCH", "--input", "-",
        input=json.dumps({"body": body}).encode())
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as summary:
        print(f"[Review the unpublished draft](https://github.com/{REPO}/releases)\n\n"
              f"Compare this SHA-256 with the signing run before publishing: `{state['digest']}`", file=summary)


def main(action):
    commit = os.environ["GITHUB_SHA"]
    head = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
    if os.environ["GITHUB_REPOSITORY"] != REPO or os.environ["GITHUB_REF"] != "refs/heads/main" or head != commit:
        raise ValueError("Expected the public main checkout.")
    tag = RELEASE["release_tag"](RELEASE["INFO"].read_text())
    draft, apk = current(tag, commit)
    tmp = Path(os.environ["RUNNER_TEMP"])
    if action == "download":
        download(tmp, draft, apk)
    elif action == "update":
        update(tmp, draft, apk, tag, commit)
    else:
        raise ValueError("Expected download or update.")


if __name__ == "__main__":
    main(sys.argv[1])
