#!/usr/bin/env python3
"""Prepare a small public record from the APK verified in this workflow run."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
INFO = ROOT / "TMessagesProj/src/main/java/org/telegram/messenger/JgReleaseInfo.java"
ABIS = {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}


def required(pattern, source):
    match = re.search(pattern, source, re.M)
    if not match:
        raise ValueError(f"Missing release field matching {pattern}")
    return match[1]


def release_version(source):
    version = required(r'\bJERKGRAM_VERSION\s*=\s*"([0-9]+\.[0-9]+\.[0-9]+) Stable";', source)
    build = int(required(r"\bJERKGRAM_BUILD\s*=\s*([0-9]+);", source))
    return version, build


def release_tag(source):
    version, build = release_version(source)
    return f"v{version}-build.{build}"


def release_data(source, properties, changelog, info, pin, commit, apk, digest, size):
    version, build = release_version(source)
    base = int(required(r"^APP_VERSION_CODE=(\d+)$", properties))
    telegram = required(r"^APP_VERSION_NAME=([0-9.]+)$", properties)
    label = f"{version} Stable · Build {build}"
    heading = f"## {label}\n"
    if changelog.count(heading) != 1:
        raise ValueError(f"Expected one changelog section for {label}")
    notes = changelog.split(heading, 1)[1].split("\n## ", 1)[0].strip()
    revision = required(r"\AJerkgram-universal-([0-9a-f]{7,40})\.apk\Z", apk)
    if not notes or not re.fullmatch(r"[a-f0-9]{40}", commit) or not commit.startswith(revision):
        raise ValueError("Missing release notes or APK revision mismatch")
    if (info["package"] != "com.jerkgram.android" or set(info["abis"]) != ABIS
            or info["versionCode"] != base * 10 + 9 or info["versionName"] != telegram
            or info["sha256"] != digest or info["bytes"] != size
            or not re.fullmatch(r"[0-9a-f]{64}", digest)
            or not re.fullmatch(r"[0-9a-f]{64}", pin) or info["certificateSha256"] != pin):
        raise ValueError("APK verification record does not match the release inputs")
    repo = "https://github.com/jerkgram/Jerkgram-Android"
    src = f"{repo}/tree/{commit}"
    notes = notes.replace("](docs/", f"]({repo}/blob/{commit}/docs/")
    notes += (f"\n\n[Source]({src}) · [Build guide]({src}/BUILDING.md) · "
              f"[Third-party notices]({src}/THIRD_PARTY_NOTICES.md)\n\n"
              f"Universal APK · Telegram {telegram} · Android versionCode {info['versionCode']}\n\n"
              f"APK SHA-256 `{digest}`\n\nSigning certificate SHA-256 `{pin}`\n")
    record = {key: info[key] for key in ("package", "versionCode", "versionName", "minSdk",
              "abis", "sha256", "certificateSha256", "bytes", "baselineCompared", "deviceInstallationTested")}
    record.update(title=f"Jerkgram Android {label}", tag=release_tag(source), commit=commit,
                  apk=apk, variant="afatRelease", source=src, submodules=f"{src}/docs/dependencies.json")
    return record, notes


def prepare(folder, destination):
    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    if commit != os.environ["GITHUB_SHA"] or os.environ["GITHUB_REPOSITORY"] != "jerkgram/Jerkgram-Android":
        raise ValueError("Release requires the checked-out public source commit")
    apk, = folder.glob("*.apk")
    info = json.loads(apk.with_suffix(".install-info.json").read_text())
    pin = (ROOT / ".github/signing-certificate.sha256").read_text().strip()
    digest = hashlib.sha256()
    with apk.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    if digest.hexdigest() != os.environ["APK_DIGEST"]:
        raise ValueError("Uploaded artifact digest differs from the signed APK")
    record, notes = release_data(INFO.read_text(), (ROOT / "gradle.properties").read_text(),
                                 (ROOT / "CHANGELOG.md").read_text(), info, pin, commit, apk.name,
                                 digest.hexdigest(), apk.stat().st_size)
    destination.mkdir()
    (destination / "build-info.json").write_text(json.dumps(record, indent=2, ensure_ascii=False) + "\n")
    (destination / "notes.md").write_text(notes)
    (destination / "signing-certificate.sha256").write_text(pin + "\n")


if __name__ == "__main__":
    prepare(Path(sys.argv[1]), Path(sys.argv[2]))
