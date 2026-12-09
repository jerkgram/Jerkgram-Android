#!/usr/bin/env bash
# JG: install the same Android toolchain used by the local working build.
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
if ! command -v sdkmanager >/dev/null 2>&1; then
    tools_tmp="$(mktemp -d)"
    trap 'rm -rf "$tools_tmp"' EXIT
    curl --fail --location --retry 3 \
        https://dl.google.com/android/repository/commandlinetools-linux-15859902_latest.zip \
        --output "$tools_tmp/tools.zip"
    printf '%s  %s\n' \
        '4e4c464f145a7512b57d088ac6c278c03c9eea610886b35a5e0804e74eedf583' \
        "$tools_tmp/tools.zip" | sha256sum --check --status
    unzip -q "$tools_tmp/tools.zip" -d "$tools_tmp"
    mkdir -p "$ANDROID_HOME/cmdline-tools"
    mv "$tools_tmp/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
fi
# JG: SDK licensing stays in the isolated build environment.
sdkmanager --sdk_root="$ANDROID_HOME" --licenses <<< $'y\ny\ny\ny\ny\ny\ny\ny\ny\ny\ny\ny\ny\ny\ny\ny\ny\ny\ny\ny' >/dev/null
sdkmanager --sdk_root="$ANDROID_HOME" \
    'platform-tools' 'platforms;android-36' 'build-tools;36.0.0' \
    'ndk;27.2.12479018' 'ndk;28.2.13676358' 'cmake;3.22.1'
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties
# JG: SDK-only setup lets independent builders configure their own API identity.
if [[ "${1:-}" != "--sdk-only" ]]; then
    python3 scripts/restore-private-config.py
fi
printf '\nAndroid build environment is ready.\n'
