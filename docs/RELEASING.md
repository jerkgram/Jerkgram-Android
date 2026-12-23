# Building and verifying an Android release

## Configure signing once

The [Build APK workflow](https://github.com/jerkgram/Jerkgram-Android/actions/workflows/build-apk.yml)
builds the selected commit of public `main`. Only trusted maintainers should have
write access. Review changes to the workflow, build scripts and dependencies
before using release credentials.

Set `JG_BUILD_CONFIG` as a [repository Actions secret](https://github.com/jerkgram/Jerkgram-Android/settings/secrets/actions/new).
Use the original JSON backup containing the keystore, signing properties,
Telegram configuration and service files in the [expected format](../scripts/restore-private-config.py).
With GitHub CLI you can read the backup directly from a protected file.

```sh
gh secret set JG_BUILD_CONFIG --repo jerkgram/Jerkgram-Android < /secure/JG_BUILD_CONFIG.json
```

GitHub does not share repository secrets across repositories or return their
values through its API. Keep a secure backup. Never commit the backup, paste it
into workflow inputs or attach it to a release. The public certificate fingerprint
verifies the signer. Signing updates requires the original private key.

## Build from public main

1. Open [Build APK](https://github.com/jerkgram/Jerkgram-Android/actions/workflows/build-apk.yml)
   and choose **Run workflow**. Start a new run to use the current workflow.
   Re-running an older job uses its original commit.
2. Select **main** and **universal**. Enable **Attach this build to an unpublished
   release draft** to prepare a release. Leave it off to get just the signed APK.
   The **arm64-v8a** option is available for APK-only builds.
3. Choose **Run workflow**. The build checks the source commit and signing
   configuration, builds the standalone APK and verifies its signature,
   package, version, ABIs, alignment and uploaded SHA-256. Download the APK
   from the run summary. No prebuilt APK or draft is needed.
4. If requested, a separate job takes that run’s verified APK and build record
   and attaches the APK, checksums and metadata to an unpublished
   [release draft](https://github.com/jerkgram/Jerkgram-Android/releases).
   It may retarget an empty draft for the same version. It refuses to move
   tags or replace conflicting files. Review the draft before publishing.

Pushes do not start a build. The workflow never publishes a release.

## Match the binary to the source

1. Record the full source commit, recursive submodule revisions, variant, ABIs
   and toolchain used for the APK. Identify the corresponding public source
   revision and document any configuration differences.
2. Check the [version identifiers](SOURCE_PROVENANCE.md) against the APK.
   The Jerkgram build number and Android version code are separate counters.
3. Review the APK and source tree for signing keys, service secrets, access
   tokens, account data, logs and local configuration. Keep sensitive values
   out of reports.

## Inspect the APK

Use Android SDK Build Tools 36.0.0. The [verifier](../scripts/verify-apk.py)
checks the official package, [signing certificate](../.github/signing-certificate.sha256),
version code, standalone manifest, alignment and native libraries. Supply the
previous APK to check signing and version continuity.

```sh
python3 scripts/verify-apk.py arm64-v8a --apk candidate.apk --installed-apk previous.apk
sha256sum candidate.apk > candidate.apk.sha256
```

Use `universal` for a multi-ABI APK. Omit `--installed-apk` for the first
release. The verifier writes a sibling `.install-info.json` file. Compare the
APK digest with that file and record the certificate fingerprint separately.
A [self-build](../BUILDING.md) has its own package and signing key.

## Publish

- Verify clean installation and upgrade on a test device. Check account access,
  settings and local history after the upgrade. Disclose any checks still pending.
- Tag the exact public commit. Include a short changelog, version identifiers,
  supported ABIs, source link and [recursive checkout instructions](../BUILDING.md).
- Attach the original APK, its SHA-256 checksum, the certificate fingerprint,
  build provenance and required notices. GitHub source archives omit submodules.
- Compare the downloaded asset's size and SHA-256 with the verified local file.
