# Verifying an Android release

Use the original signed standalone APK and its build record. Keep the distribution
workflow manual. A source change does not authorize a build or a release.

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
