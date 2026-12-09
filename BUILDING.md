# Building Jerkgram Android

These commands are provided for a developer to run. They were **not executed**
during public-source preparation; neither compilation nor installation is certified.

## 1. Check out a complete revision

```sh
git clone --recurse-submodules https://github.com/jerkgram/Jerkgram-Android.git
cd Jerkgram-Android
# For a published APK, check out the exact tag named in its Release first.
git submodule update --init --recursive
```

Do not update submodules to their latest branches: gitlinks pin the revisions used
by the source. [docs/dependencies.json](docs/dependencies.json) lists them.
The Xiph directories are vendored source, despite their legacy `.gitmodules` entries.
GitHub's automatic ZIP/tarball does not include submodule contents.

## 2. Toolchain

Use Linux x86-64, Git, Python 3, curl/unzip and JDK 17. Install Android SDK 36,
build-tools 36.0.0, CMake 3.22.1, NDK 27.2.12479018 and NDK 28.2.13676358
(the included Media3 build needs the latter). Set `ANDROID_HOME`/`ANDROID_SDK_ROOT`.
The wrapper pins Gradle 9.9.2; the root build pins AGP 9.5.2.

The optional SDK installer downloads the pinned command-line tools, checks their
SHA-256 and installs the packages above. Running it accepts the Android SDK licenses;
read and accept those terms yourself before using this command:

```sh
bash scripts/setup-android.sh --sdk-only
```

Alternatively install these versions in Android Studio and set `sdk.dir` in the
ignored `local.properties`. Allow substantial disk space for recursive native
sources, Gradle dependencies and intermediates. Gradle resolves external SDKs
from Google Maven, Maven Central and Huawei's repository. See the exact dependency
declarations in the root/module `build.gradle` files and the included Media3 build.

## 3. Independent self-build: your own API identity

Register an application at https://my.telegram.org/apps and comply with
https://core.telegram.org/api/terms. Do not use someone else's API credentials.

```sh
mkdir -p .local
cp config/self-build.example.json .local/build-config.json
chmod 600 .local/build-config.json
```

Edit `.local/build-config.json`: replace `api_id` and `api_hash` with your own
values. The example is deliberately invalid, not a working credential. Then:

```sh
python3 scripts/configure-self-build.py
./gradlew --no-daemon -PJG_SELF_BUILD=true -PJG_BUILD_ABIS=arm64-v8a \
  :TMessagesProj_AppStandalone:assembleAfatDebug
```

For other devices select `armeabi-v7a`, `x86`, `x86_64`, or omit `JG_BUILD_ABIS`
for all four ABIs. The APK is written under
`TMessagesProj_AppStandalone/build/outputs/apk/afat/debug/` (the build plugin names
it `app.apk`). This path is specified by source, not observed build output here.

The self-build package is `com.jerkgram.android.selfbuild`. AGP uses the developer's
local debug keystore. Preserve that keystore for updates to your own installation.
It **cannot update an official Jerkgram APK** and does not share its local data.
Do not uninstall the official client to install this separate package.

`BuildVars.java`, `.local/`, service JSON and keys are ignored. The generator refuses
to overwrite an existing BuildVars; review/move that file yourself when changing
identity. Self-build disables official-only carrier verification/passkeys and
upstream self-updates. It does not bypass Telegram's Premium or transcription gates.

### Optional services

No fabricated Firebase/Huawei configuration is needed for the basic self-build.
Without real service credentials, Firebase push, Google sign-in and Maps are not
configured; their runtime availability is not established by a successful build.
If enabling them, register **your package and signing certificate** in your service
project, place your own `google-services.json` in `TMessagesProj/` and
`TMessagesProj_AppStandalone/`, and configure the corresponding BuildVars fields.
For Maps, supply your own `JG_SELF_MAPS_KEY` environment value. Never commit these
files or values. Signing-bound integrations require their own provider setup.

## 4. Native dependencies and rebuilding prebuilts

The repository includes the upstream static libraries consumed by CMake, their
headers, pinned source dependencies and `TMessagesProj/jni/prebuild/` recipes.
Their sizes/SHA-256 are inventoried in [docs/prebuilt-artifacts.json](docs/prebuilt-artifacts.json).
This inventory does not claim byte-for-byte reproducibility.

To rebuild the static libraries from source, install the host tools used by the
recipes (CMake, Ninja, Make, pkg-config, Meson, NASM, a C/C++ toolchain, Rust/rustup)
and the four Android Rust targets:

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi \
  i686-linux-android x86_64-linux-android
bash TMessagesProj/jni/prebuild/build_all.sh
```

Read `prebuild/common.sh` and each recipe for overrides and toolchain requirements.
Nova's pinned source may specify its own Rust toolchain. `build_all.sh` replaces
existing prebuilt outputs and now includes tinyasr and Nova alongside tinylid.
It was not run during publication. Source for nested dependencies is obtained with
recursive submodule initialization; Cargo.lock files and package manifests live in
those pinned trees. ASR model weights are fetched by the app through the relevant
model APIs, not embedded as secret build inputs.

The original Dockerfile remains an upstream multi-distribution recipe, requiring
private service/signing setup. Use the explicit self-build commands above for the
public configuration; the Docker recipe was not validated during publication.

## 5. Official signed distribution (maintainers)

Official builds keep `com.jerkgram.android` and the original signing identity.
Do not use `JG_SELF_BUILD` or replace the pinned certificate to repair an update.
The existing `scripts/build-apk.sh` and manual **Build APK** workflow use the
encrypted `JG_BUILD_CONFIG` secret. No workflow runs automatically on push.

`JG_BUILD_CONFIG` is JSON consumed by `scripts/restore-private-config.py`:

- `files`: base64 content for the **exact allowlist** in that script: BuildVars,
  `TMessagesProj/config/release.keystore`, all five Google service files, and
  Huawei `agconnect-services.json`.
- `signing`: `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`, `RELEASE_STORE_PASSWORD`.
- `manifest_keys`: the required Maps placeholder, currently `JG_MAPS_KEY_1`.

Configure it in repository **Settings → Secrets and variables → Actions** without
pasting it into issues, commits or chat. Secrets in another repository are not
automatically available here. Do not publish the bundle. The public certificate
fingerprint in `.github/signing-certificate.sha256` is intentionally retained.

After an authorized build, verify the APK and publish it using the process in
[docs/RELEASING.md](docs/RELEASING.md). Publication of this repository itself did
not run or monitor any build.
