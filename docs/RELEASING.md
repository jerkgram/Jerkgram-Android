# Verifying an Android release

Use the original signed standalone APK and its build record. Keep the distribution
workflow manual. A source change does not authorize a build or a release.

## One-time setup for maintainers

The existing signing workflow reads `JG_BUILD_CONFIG` from
[GitHub Actions secrets](https://github.com/jerkgram/Jerkgram-Android/settings/secrets/actions).
GitHub does not automatically share this value between repositories or return a
previously saved value. Only a trusted maintainer with the original secure backup
can provision it. The [restore script](../scripts/restore-private-config.py)
defines the accepted format. Keep the signing key out of source, chat, logs and
workflow inputs. Review repository write permissions and workflow changes before
granting access to signing credentials. The workflow never transfers credentials
from another repository or falls back to another signing identity.

## Prepare a draft from GitHub

1. Open [Build APK](https://github.com/jerkgram/Jerkgram-Android/actions/workflows/build-apk.yml) and choose **Run workflow**.
2. Select `main` and `universal`. Enable **Prepare a draft GitHub Release**. Leave it off for an APK download only.
3. Confirm that the selected commit is the intended release source. Missing configuration stops the job before the SDK download.
4. Open [Releases](https://github.com/jerkgram/Jerkgram-Android/releases). Check the draft, its source SHA, APK, checksum, signing fingerprint and build record. Perform the device checks below before selecting **Publish release**.

The workflow signs `afatRelease`, checks the APK and downloads the same artifact
into a separate job with release write access. It creates a draft for the selected
commit. The version and build in JgReleaseInfo must have a matching heading in
CHANGELOG.md. The tag format is `v1.1.0-build.4`. Existing tags are never moved.
The ordinary build job has read-only repository access. No push triggers a build.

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
