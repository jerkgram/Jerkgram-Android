# Verifying an Android release

Use the original signed standalone APK and its build record. Keep the distribution
workflow manual. A source change does not authorize a build or a release.

## Sign an exact copy of the public source

Keep the original `JG_BUILD_CONFIG` Actions secret in the trusted signing
repository. GitHub does not share repository secrets across repositories.
Never transfer keys in source, artifacts, release files or workflow inputs.

1. Mirror the reviewed public `main` commit to a `release/*` branch in the
   private signing repository. Preserve its Git SHA. Review workflow changes
   before granting any commit access to the release configuration.
2. Run **Build APK** on that private branch with **universal**. Leave the
   draft option off. The workflow checks the public commit before installing
   the SDK. It verifies the pinned certificate and the signed APK.
3. Download the original `.apk` artifact and save the SHA-256 from the summary.
4. In [Releases](https://github.com/jerkgram/Jerkgram-Android/releases), edit
   the unpublished draft for this build. Target the exact public commit and
   use the version tag from the changelog, for example `v1.1.0-build.4`.
   Attach the APK with its original name and select **Save draft**. Leave
   tag creation until publication.
5. On public [Build APK](https://github.com/jerkgram/Jerkgram-Android/actions/workflows/build-apk.yml),
   select **main**, **universal** and **Prepare or verify the public release draft**.
   With no signing configuration this checks the uploaded package, signature,
   version, ABIs, alignment and GitHub asset digest. It adds checksums, a build
   record and verification details to the draft. Leaving the option off checks
   the APK without modifying the draft.
6. Compare the public SHA-256 with the private signing summary. A filename
   alone cannot establish source provenance. Check the draft and test the
   update on a device before selecting **Publish release**.

If the public repository already has its own approved signing configuration,
the original single-repository workflow can still build a signed APK and
create a new draft in one run. Existing tags are never moved. Pushes do not
start builds.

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
