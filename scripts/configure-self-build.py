#!/usr/bin/env python3
"""Generate ignored BuildVars using a developer's own Telegram API identity.

This script does not build, start Gradle, create keys, or contact any service.
"""
import json
import os
import re
from pathlib import Path


def main():
    root = Path(__file__).resolve().parents[1]
    config = root / '.local/build-config.json'
    try:
        data = json.loads(config.read_text())
    except (OSError, ValueError):
        raise SystemExit('Create .local/build-config.json using config/self-build.example.json. Values are never logged.')
    app_id, app_hash = data.get('api_id'), data.get('api_hash')
    if type(app_id) is not int or not 0 < app_id < 2147483647:
        raise SystemExit('api_id must be your positive Telegram API application ID.')
    if not isinstance(app_hash, str) or not re.fullmatch(r'[0-9a-fA-F]{32}', app_hash):
        raise SystemExit('api_hash must be your 32-character Telegram API hash.')
    target = root / 'TMessagesProj/src/main/java/org/telegram/messenger/BuildVars.java'
    if target.exists():
        raise SystemExit('BuildVars.java already exists. Review and move it aside before generating a different identity.')
    source = (root / 'config/BuildVars.java.template').read_text()
    source = source.replace('@APP_ID@', str(app_id)).replace('@APP_HASH@', app_hash)
    # Exclusive creation prevents replacing official credentials or following a symlink.
    with open(target, 'x', opener=lambda name, flags: os.open(name, flags, 0o600)) as stream:
        stream.write(source)
    print('Created ignored self-build configuration. Use -PJG_SELF_BUILD=true for Gradle.')


if __name__ == '__main__':
    main()
