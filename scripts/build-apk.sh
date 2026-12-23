#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
case "${1:-arm64-v8a}" in
    arm64-v8a) build_abis='arm64-v8a' ;;
    universal) build_abis='armeabi-v7a,arm64-v8a,x86,x86_64' ;;
    *) printf 'Usage: %s [arm64-v8a|universal]\n' "$0" >&2; exit 2 ;;
esac
git submodule update --init --recursive
python3 scripts/restore-private-config.py
export CMAKE_BUILD_PARALLEL_LEVEL="${CMAKE_BUILD_PARALLEL_LEVEL:-2}"
./gradlew --no-daemon --max-workers=2 \
    '-Dorg.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8' \
    "-PJG_BUILD_ABIS=$build_abis" \
    :TMessagesProj_AppStandalone:verifyJerkgramApkSigning \
    :TMessagesProj_AppStandalone:assembleAfatRelease
mkdir -p dist
source_apk='TMessagesProj_AppStandalone/build/outputs/apk/afat/release/app.apk'
test -s "$source_apk"
build_revision="$(git rev-parse --short HEAD)"
staging=$(mktemp -d dist/.apk-XXXXXXXX)
trap 'rm -rf -- "$staging"' EXIT
name="Jerkgram-${1:-arm64-v8a}-$build_revision.apk"
cp "$source_apk" "$staging/$name"
python3 scripts/verify-apk.py "${1:-arm64-v8a}" --apk "$staging/$name"
(cd "$staging" && sha256sum "$name" > "$name.sha256")
output_dir=$(mktemp -d "dist/build-$build_revision-XXXXXXXX")
mv "$staging"/* "$output_dir/"
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
    printf 'artifact_dir=%s\n' "$output_dir" >> "$GITHUB_OUTPUT"
fi
printf '\nAPK: %s/%s\n' "$output_dir" "$name"
