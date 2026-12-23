# Source provenance

Jerkgram is based on [Telegram for Android](https://github.com/DrKLO/Telegram).
The [initial public source tree](https://github.com/jerkgram/Jerkgram-Android/tree/b1935f2cdca5b94aad20ddb58e6fcf4839bf4b95)
includes the Android client, native sources, resources and build recipes.
The [Build 3 metadata change](https://github.com/jerkgram/Jerkgram-Android/commit/0cd743868b75724791013408a78912170c52ab7d)
sets the Jerkgram release label. Later changes on `main` appear in the
[changelog](../CHANGELOG.md).

## Version identifiers

| Identifier | Value | Source |
| --- | --- | --- |
| Jerkgram release | 1.1.0 Stable · Build 4 | [JgReleaseInfo.java](../TMessagesProj/src/main/java/org/telegram/messenger/JgReleaseInfo.java) |
| Telegram base | 13.4.0 | [gradle.properties](../gradle.properties) |
| Android version code | 7375 base, 73759 for afat | [APK verifier](../scripts/verify-apk.py) |

For a distributed APK, use the public source revision recorded with that
[release](https://github.com/jerkgram/Jerkgram-Android/releases). The release
label alone cannot identify the exact source or signing certificate.

The Winter update includes all seven decoration sets. The official build uses
`afatRelease` with the original package name and signing certificate. A release
draft contains the public source commit and artifact digest in `build-info.json`.
An APK produced from another commit can have a different digest.

## Dependencies and configuration

- [Dependency revisions](dependencies.json) record the submodule paths, URLs,
  commits and license locations. Use a recursive checkout to obtain them.
- [Native library inventory](prebuilt-artifacts.json) records file sizes and
  SHA-256 digests of the bundled libraries. Rebuilding with another toolchain
  can change these digests.
- The [self-build template](../config/BuildVars.java.template) is based on
  [Telegram's BuildVars](https://github.com/DrKLO/Telegram/blob/378037ad3c81fe838d8e16fbf3af0b4b58e9f0df/TMessagesProj/src/main/java/org/telegram/messenger/BuildVars.java).
  Supply your own Telegram API credentials as described in the [build guide](../BUILDING.md).
  The official signing key and service credentials are excluded.

## Attribution

The dialog-scoped archive lookup was inspired by Radolyn's
[DeletedMessageDao](https://github.com/AyuGram/AyuGram4A/blob/7013145676d36d82ee13c02a89f72097b7490dcd/TMessagesProj/src/main/java/com/radolyn/ayugram/database/dao/DeletedMessageDao.java)
in AyuGram4A (© 2023 Radolyn, GPL v2). Jerkgram implements batched lookups
against its own local database.

See the [license](../LICENSE) and [third-party notices](../THIRD_PARTY_NOTICES.md)
for upstream authorship and distribution requirements.
