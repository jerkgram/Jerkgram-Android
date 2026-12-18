# Building Jerkgram for Android

This guide builds a debug APK on Linux using your own Telegram API credentials.
The self-build uses the package `com.jerkgram.android.selfbuild` and your local
debug signing key. It installs alongside `com.jerkgram.android`, keeps its data
separate and cannot update an official Jerkgram APK.

## 1. Get the source

```sh
git clone --recurse-submodules https://github.com/jerkgram/Jerkgram-Android.git
cd Jerkgram-Android
```

For a specific release, check out the tag listed in its release notes. After
switching revisions, synchronize the submodules with the selected commit.

```sh
git submodule sync --recursive
git submodule update --init --recursive
```

GitHub’s source ZIP and tarball omit submodule contents. Keep the revisions
[pinned by the repository](docs/dependencies.json). The Xiph directories are
vendored despite their legacy entries in `.gitmodules`.

## 2. Install the toolchain

Use a Linux x86-64 host with Git, Python 3, curl, unzip and JDK 17. Allow room
for native sources, dependency caches and build intermediates.

| Component | Version |
| --- | --- |
| Android SDK Platform | 36 |
| Android SDK Build Tools | 36.0.0 |
| CMake | 3.22.1 |
| Android NDK for the app | 27.2.12479018 |
| Android NDK for Media3 | 28.2.13676358 |
| Gradle wrapper | 9.9.2 |
| Android Gradle Plugin | 9.5.2 |

Install both NDK versions side by side using Android Studio’s SDK Manager.
Set `ANDROID_HOME` to the SDK directory or set `sdk.dir` in the ignored
`local.properties` file. If you also set `ANDROID_SDK_ROOT`, use the same path.

Alternatively, the [SDK setup script](scripts/setup-android.sh) downloads and
verifies the command-line tools by SHA-256 and installs the pinned SDK packages.
**The script accepts the Android SDK licenses automatically.** Review the terms
before running it.

```sh
bash scripts/setup-android.sh --sdk-only
```

The Gradle wrapper resolves dependencies from Google Maven, Maven Central and
Huawei’s repository. Version declarations live in the root and module
`build.gradle` files and the included Media3 build.

## 3. Configure your Telegram API credentials

[Register an application](https://my.telegram.org/apps) and review the
[Telegram API Terms](https://core.telegram.org/api/terms). From the repository
root, make a local copy of the [configuration template](config/self-build.example.json).

```sh
mkdir -p .local
cp config/self-build.example.json .local/build-config.json
chmod 600 .local/build-config.json
```

Replace the placeholder `api_id` and `api_hash` in `.local/build-config.json`
with your own values. Generate the local configuration.

```sh
python3 scripts/configure-self-build.py
```

The generator refuses to overwrite an existing `BuildVars.java`. If you change
API identities, review the existing file and move it to a secure location first.
Keep `.local/`, generated credentials, service configuration and signing keys
out of version control.

## 4. Build the APK

For a modern ARM64 phone, run the following command from the repository root.

```sh
./gradlew --no-daemon -PJG_SELF_BUILD=true -PJG_BUILD_ABIS=arm64-v8a \
  :TMessagesProj_AppStandalone:assembleAfatDebug
```

For a different target, replace `arm64-v8a` with `armeabi-v7a`, `x86` or
`x86_64`. Omit `-PJG_BUILD_ABIS=arm64-v8a` to include all four architectures.
Keep `-PJG_SELF_BUILD=true` in either case.

The configured output path is
`TMessagesProj_AppStandalone/build/outputs/apk/afat/debug/app.apk`.
Keep your local debug keystore so you can install future self-builds over the
same package. You can leave the official Jerkgram installation in place.

## Optional services

The basic self-build does not require Firebase or Huawei credentials. Firebase
push, Google sign-in and Maps need separate provider configuration.

- Register your self-build package and signing certificate with the provider.
- For Google services, place your own `google-services.json` in both
  `TMessagesProj/` and `TMessagesProj_AppStandalone/`. Configure the relevant
  fields in `BuildVars.java`.
- For Maps, provide your own `JG_SELF_MAPS_KEY` environment variable.

Self-builds disable official-only carrier verification, passkeys and upstream
self-updates. Telegram’s subscription and transcription requirements still apply.
The app downloads speech models through the model APIs at runtime.

## Rebuild native libraries

The standard build uses the included static libraries. The [artifact inventory](docs/prebuilt-artifacts.json)
lists their sizes and SHA-256 hashes. Rebuilding them is optional and may produce
different hashes.

Install CMake, Ninja, Make, pkg-config, Meson, NASM, a C/C++ toolchain and Rust
with rustup. Review [common.sh](TMessagesProj/jni/prebuild/common.sh) and the
[individual recipes](TMessagesProj/jni/prebuild/) for toolchain overrides.
Nova may pin its own Rust toolchain. The recursive checkout provides nested
dependencies and their package manifests and lockfiles.

**The last command replaces existing native outputs**, including tinyasr,
tinylid and Nova.

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi \
  i686-linux-android x86_64-linux-android
bash TMessagesProj/jni/prebuild/build_all.sh
```

## Official distribution

Official packages use a separate signing identity. The upstream Dockerfile and
the manual distribution workflow require maintainer credentials. Keep the
[certificate fingerprint](.github/signing-certificate.sha256) intact and follow
the [release and verification guide](docs/RELEASING.md) for signed releases.
