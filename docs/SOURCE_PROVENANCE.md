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
(the current afat plugin produces `73749`). On 2026-12-09 the owner approved
**Jerkgram 1.0.0 Stable, Build 3** for `JgReleaseInfo`. That separate release counter
does not replace Android's versionCode, and neither value identifies a verified
release APK. An existing APK with source provenance is still required before a
corresponding binary release can be published.

## Authorship correction and release metadata

At the owner's request, both author and committer of the initial public snapshot
were changed to `len1negr1b <159581447+len1negr1b@users.noreply.github.com>`.
The rewritten initial commit is `b1935f2cdca5b94aad20ddb58e6fcf4839bf4b95`; its
source tree is byte-for-byte identical to the original public commit.
The original history remains available on
[`backup/main-before-authorship-2026-12-09`](https://github.com/jerkgram/Jerkgram-Android/tree/backup/main-before-authorship-2026-12-09),
pointing to `cf228e9bc21567fc2f6c9180d2747330cacc225e`, and in a verified local Git
bundle. The branch replacement uses a lease for that exact old main commit.

The subsequent release-metadata change updates only the Jerkgram label/build and
publication documentation. Upstream copyright notices, licenses, dependency pins,
the official signing certificate pin and Android's package versionCode are retained.

No Gradle invocation, compilation, app launch, CI dispatch, CI monitoring or device
test occurred during publication. Source/build-script inspection, secret scanning,
hash inventories and Git checks do not establish runtime correctness or exact
APK/source correspondence.

## Source-only validation

- At initial publication all application Java, XML and assets matched the originating
  development commit. The later owner-approved Java change is limited to the release
  label/build and their comments in `JgReleaseInfo.java`.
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
