# Publishing an existing official APK

Publishing source is separate from building. Never start or monitor a build without
the owner's explicit authorization. This process uses an **already built** APK.

1. Establish the APK's exact source commit, full recursive dependency revisions,
   build variant and private configuration revision from the producing build's
   retained provenance. A filename, app version or checksum alone cannot prove it.
   Do not tag today's source as an older APK's source. If its source differs, first
   publish the correct sanitized source snapshot and tag that revision.
2. Get the intended Jerkgram version from the maintainer. Read package/versionCode
   from the APK, not an announcement for the iOS client. Do not silently replace
   the Jerkgram development label with an invented release number.
3. Verify the existing binary with Android build-tools `apksigner verify --verbose
   --print-certs`, ZIP integrity, package/version/ABI and the pinned signing
   certificate. `scripts/verify-apk.py` implements these file checks for the current
   official afat variant; it also compares an installed baseline APK when supplied.
   This is binary inspection, not a build or installation test.
4. Create a tag pointing at the exact public source commit. The Release body must
   state the Jerkgram version, Telegram base, package/versionCode, variant/ABIs,
   source commit and any source/binary configuration differences, changelog and
   actual testing limits. Never publish credentials or private signing material.
5. Upload the original `.apk`, a SHA-256 checksum file, its public certificate
   fingerprint, and a provenance document tying that exact APK hash to the source
   and dependencies. Include required third-party notices with the distribution.
   Link the source tag and recursive clone instructions; automatic source ZIPs
   alone omit submodules.
6. Verify the published asset name, size and SHA-256 against the local APK. Do not
   rename an outer artifact ZIP to `.apk`. Prefer a prerelease when runtime and
   upgrade validation have not been completed; disclose what remains untested.

The initial source publication has **no matched APK**, so it does not create a
binary Release or a misleading release tag. The existing manual workflow remains
available to maintainers but was neither launched nor monitored for publication.
