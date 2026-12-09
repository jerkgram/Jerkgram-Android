#!/usr/bin/env python3
"""JG: restore build credentials from an encrypted GitHub secret, never from Git."""
import base64
import json
import os
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ALLOWED = {
    "TMessagesProj/src/main/java/org/telegram/messenger/BuildVars.java",
    "TMessagesProj/config/release.keystore",
    "TMessagesProj/google-services.json",
    "TMessagesProj_App/google-services.json",
    "TMessagesProj_AppStandalone/google-services.json",
    "TMessagesProj_AppHockeyApp/google-services.json",
    "TMessagesProj_AppHuawei/google-services.json",
    "TMessagesProj_AppHuawei/agconnect-services.json",
}
SIGNING_KEYS = {"RELEASE_KEY_ALIAS", "RELEASE_KEY_PASSWORD", "RELEASE_STORE_PASSWORD"}


def compatible_build_vars(contents):
    """JG: adapt legacy private bundles to the upstream configuration API.

    This is not an API identity or credential. Keep an explicit value intact;
    otherwise fail closed until the owner configures carrier verification.
    """
    source = contents.decode("utf-8")
    # JG: Telegram 13.4 moved the server currency set into typed AppConfig.
    # Apply this even when a bundle already declares SUPPORTS_FPNV.
    source = source.replace(
        "MessagesController.getInstance(UserConfig.selectedAccount).directPaymentsCurrency",
        "MessagesController.getInstance(UserConfig.selectedAccount).config.directPaymentsCurrency.get()",
    )
    if re.search(r"\bboolean\s+SUPPORTS_FPNV\b", source):
        return source.encode("utf-8")
    closing = source.rfind("}")
    if closing < 0:
        raise ValueError("Invalid BuildVars class layout")
    return (source[:closing] + "    // JG: legacy private configuration has no carrier-login authorization.\n"
            + "    public static boolean SUPPORTS_FPNV = false;\n" + source[closing:]).encode("utf-8")


def write_private(target, contents):
    target.parent.mkdir(parents=True, exist_ok=True)
    temporary = target.with_name(target.name + ".jg-private-tmp")
    with open(temporary, "wb", opener=lambda path, flags: os.open(path, flags, 0o600)) as stream:
        stream.write(contents)
        stream.flush()
        os.fsync(stream.fileno())
    temporary.chmod(0o600)
    temporary.replace(target)


def restore():
    raw = os.environ.get("JG_BUILD_CONFIG")
    if not raw:
        if all((ROOT / name).is_file() for name in ALLOWED) and (ROOT / ".cloud/signing.properties").is_file():
            build_vars = ROOT / "TMessagesProj/src/main/java/org/telegram/messenger/BuildVars.java"
            existing = build_vars.read_bytes()
            compatible = compatible_build_vars(existing)
            if compatible != existing:
                write_private(build_vars, compatible)
            print("Private build configuration is already present.")
            return
        raise SystemExit("Missing JG_BUILD_CONFIG. Configure the GitHub Actions/Codespaces secret first.")
    config = json.loads(raw)
    if set(config.get("files", {})) != ALLOWED or set(config.get("signing", {})) != SIGNING_KEYS:
        raise SystemExit("Unexpected private configuration layout; refusing to write files.")
    # JG: validate the entire payload before making any writes.
    files = {name: base64.b64decode(data, validate=True) for name, data in config["files"].items()}
    build_vars_path = "TMessagesProj/src/main/java/org/telegram/messenger/BuildVars.java"
    files[build_vars_path] = compatible_build_vars(files[build_vars_path])
    signing = config["signing"]
    manifest_keys = config.get("manifest_keys", {})
    if not manifest_keys or any(not re.fullmatch(r"JG_MAPS_KEY_\d+", key) for key in manifest_keys):
        raise SystemExit("Invalid manifest key names.")
    properties = {**signing, **manifest_keys}
    if any(not isinstance(v, str) or "\n" in v or "\r" in v for v in properties.values()):
        raise SystemExit("Invalid signing properties.")
    files[".cloud/signing.properties"] = ("\n".join(key + "=" + properties[key].replace("\\", "\\\\") for key in sorted(properties)) + "\n").encode()
    for name, contents in files.items():
        target = ROOT / name
        write_private(target, contents)
    print("Private build configuration restored; values are not logged.")


if __name__ == "__main__":
    restore()
