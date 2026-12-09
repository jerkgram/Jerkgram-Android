# Source provenance

Initial public source was exported from Jerkgram Android development commit
`a6af5e71eb2a49f997e686cccb318c628183a20b` on 2026-12-09. Private development history
was not transferred. This hash identifies origin, not a claim that its private
history is publicly accessible.

All tracked application implementation, resources, tests, native recipes,
prebuilts and the 23 gitlink revisions were preserved. Public preparation changes:

- Replaced private rollout/device-log/handoff documentation and machine settings
  with public build, release and licensing documentation.
- Added an explicit independent self-build mode, credential template and generator.
- Kept official signing and configuration checks unchanged for official mode.
- Kept font license notices in packaged assets.
- Included tinyasr and Nova in the native `build_all.sh` recipe.
- Inventoried dependency revisions and prebuilt hashes.

No ignored files, credentials, APKs, local databases, device logs, private signing
keys or private Git history were copied. The public BuildVars template is based
on the upstream version at `378037ad3c81fe838d8e16fbf3af0b4b58e9f0df`; it contains
no official service identity. It is not represented as the private BuildVars used
by any previously distributed APK.

The source declares Telegram package version `13.4.0`, base versionCode `7374`
(the current afat plugin produces `73749`). The Jerkgram-specific release label
in JgReleaseInfo is still a development value. Neither identifies a verified
release APK. The owner must supply the intended release version and an existing
APK with source provenance before a corresponding binary release can be published.

No Gradle invocation, compilation, app launch, CI dispatch, CI monitoring or device
test occurred during publication. Source/build-script inspection, secret scanning,
hash inventories and Git checks do not establish runtime correctness or exact
APK/source correspondence.

## Source-only validation

- All application Java, XML and assets match the originating development commit.
- All 23 gitlink revisions match; the 21 hosted on GitHub were confirmed public
  and their pinned commits available. The two Chromium-hosted dependencies
  (libyuv and libsrtp) are pinned and present in the original checkout, but remote
  access could not be verified from the publication environment.
- Public Python configuration code was parsed without execution; shell syntax,
  JSON inventories, XML manifests and BuildVars symbol coverage were checked.
- Preparation files pass Git whitespace checks; inherited upstream whitespace
  was left untouched to preserve the application snapshot.
- No APK was present in the workspace or existing private-repository Releases.
- Gitleaks 8.24.3 reported zero findings after an exact Cargo dependency-name
  false-positive exception. Scanner reports and operational logs were not published.
