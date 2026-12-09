# Jerkgram for Android

Jerkgram is a modified Telegram Android client. This repository publishes the
Android implementation, resources, native integration, pinned dependencies and
build tooling. It is not the iOS client.

Current source base: Telegram **13.4.0**, upstream commit
[`378037ad3c81fe838d8e16fbf3af0b4b58e9f0df`](https://github.com/DrKLO/Telegram/commit/378037ad3c81fe838d8e16fbf3af0b4b58e9f0df).
The owner-approved Android release label is **Jerkgram 1.0.0 Stable · Build 3**.
This names the prepared source release; no matching APK has been verified or
published yet. The initial public snapshot includes the latest Jerkgram performance changes.
See [source provenance](docs/SOURCE_PROVENANCE.md) for its exact origin and limits.

## Source and builds

```sh
git clone --recurse-submodules https://github.com/jerkgram/Jerkgram-Android.git
cd Jerkgram-Android
```

Use **[BUILDING.md](BUILDING.md)** for independent builds with your own Telegram
API identity. Private signing keys and service credentials are intentionally not
included. GitHub's automatic source ZIP does not contain submodules: use recursive
Git checkout, including when checking out a release tag.

Official APKs belong in **[Releases](https://github.com/jerkgram/Jerkgram-Android/releases)**,
with their version, exact source tag, changelog, SHA-256 and signing-certificate
fingerprint. **This source publication has no verified release APK attached yet.**
No build or device test was run as part of publication. Do not infer binary/source
correspondence from a version number or filename alone.

## Features in this source snapshot

- Jerkgram settings, privacy/Ghost controls and local message retention/history.
- Glass surfaces and customized profiles, settings and call presentation.
- User-initiated chat export to JSON/HTML through Android's document picker.
- Transfer controls, message timestamps with seconds and local media management.
- Local transcription integrations and translation. Telegram's native
  transcription remains subject to server availability and authorization.
- Analytics v3 with user controls; no account credentials belong in telemetry.

This list describes implemented source paths, not a claim that all features have
passed device testing. [Unreleased changes](CHANGELOG.md) and the
[performance audit](docs/PERFORMANCE_AUDIT_2026-12-09.md) record current work.

## License and services

Telegram-derived source headers license that code under **GPL-2.0-or-later**;
the original license text is retained in [LICENSE](LICENSE). Dependencies retain
their own licenses. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and the
license files at each pinned dependency revision. In particular tinyasr uses
GPL-3.0-or-later; do not treat all dependencies as GPL v2-only.

Using Telegram's network requires your own API identity and compliance with
[Telegram API Terms](https://core.telegram.org/api/terms). Google, Huawei and
other service SDKs have their own terms and configuration requirements.

## По-русски

Здесь опубликованы исходники Android-клиента, зависимости и инструкция
[самостоятельной сборки](BUILDING.md). Ключ подписи официального приложения,
API-данные и токены не публикуются. Самостоятельная сборка использует отдельный
пакет и не заменяет установленный официальный Jerkgram. Выпуски APK публикуются
в Releases только после установления соответствия исходникам.
