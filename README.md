# Jerkgram for Android

Jerkgram is an unofficial Telegram client for Android. It adds local message
history, chat export, privacy controls and a customizable Liquid Glass interface.

[Build from source](BUILDING.md) · [Changelog](CHANGELOG.md) · [Contributing](CONTRIBUTING.md) · [Releases](https://github.com/jerkgram/Jerkgram-Android/releases) · [License](LICENSE)

## Features

- **Privacy** — Configure read receipts, online status and typing indicators in Ghost Mode.
- **Local history** — Review saved copies of deleted messages and earlier edits. The archive can only show content the client has received.
- **Chat export** — Save a conversation or a date range as HTML or JSON. Choose media types and a destination with Android’s folder picker.
- **[Winter](docs/WINTER.md)** — Choose snowfall or flight on seven screens, preview decorations and set local profile exceptions.
- **Appearance** — Customize glass surfaces, profile backgrounds, the call screen and [graphics quality](docs/PERFORMANCE.md).
- **Media and language** — Adjust transfer speeds, manage local files, translate text and transcribe voice messages. Transcription depends on Telegram permissions and model availability.
- **Preferences** — Show seconds in message timestamps and manage analytics in settings.

## Source and releases

The current source version is **Jerkgram 1.1.0 Stable · Build 4**, based on
[Telegram for Android 13.4.0](docs/SOURCE_PROVENANCE.md).
After [configuring signing](docs/RELEASING.md), maintainers can run
[Build APK](https://github.com/jerkgram/Jerkgram-Android/actions/workflows/build-apk.yml)
on `main` to build the signed APK from source. Select `universal` and enable
`create_draft` to attach the result to an unpublished release.
The `main` branch may contain changes made after a release. To inspect the
source for a specific APK, use the tag linked in its release notes and check
the APK’s SHA-256 and signing certificate against the published values.

To build your own copy, clone the repository with its submodules. GitHub’s
source archives omit the submodule contents.

```sh
git clone --recurse-submodules https://github.com/jerkgram/Jerkgram-Android.git
cd Jerkgram-Android
```

Follow the [build guide](BUILDING.md) to configure your Telegram API credentials.
A self-build installs alongside the official Jerkgram app and keeps its data separate.

| Directory | Contents |
| --- | --- |
| [TMessagesProj](TMessagesProj/) | Shared Android client, interface, resources and native code |
| [TMessagesProj_AppStandalone](TMessagesProj_AppStandalone/) | Standalone APK module |
| [TMessagesProj/jni/prebuild](TMessagesProj/jni/prebuild/) | Recipes for rebuilding native libraries |
| [docs](docs/) | [Source provenance](docs/SOURCE_PROVENANCE.md), [dependency revisions](docs/dependencies.json) and [release verification](docs/RELEASING.md) |

## License and services

Jerkgram builds on the work of the [Telegram Android developers](https://github.com/DrKLO/Telegram)
and contributors. Telegram-derived code is licensed under **GPL-2.0-or-later**
as stated in its source headers. See [LICENSE](LICENSE) and
[third-party notices](THIRD_PARTY_NOTICES.md) for attribution and licensing.
Dependencies retain their own licenses, including **GPL-3.0-or-later** for tinyasr.

Use your own API credentials and follow the [Telegram API Terms](https://core.telegram.org/api/terms).
Google, Huawei and other service providers have separate terms.

## На русском

Jerkgram для Android — неофициальный клиент Telegram с локальным архивом сообщений,
экспортом переписок и дополнительными настройками приватности и оформления.

В разделе [«Зима»](docs/WINTER.md) доступны снегопад, полёт, украшения профилей и персональные исключения.
После [настройки подписи](docs/RELEASING.md) запустите
[Build APK](https://github.com/jerkgram/Jerkgram-Android/actions/workflows/build-apk.yml)
на ветке `main`. Чтобы прикрепить собранный APK к черновику выпуска,
выберите `universal` и включите `create_draft` у пункта **Attach this build to an unpublished release draft**.

Для [самостоятельной сборки](BUILDING.md) нужны исходники с подмодулями и
собственные API-данные Telegram. Такая сборка устанавливается рядом с официальным
Jerkgram и хранит данные отдельно. Для проверки конкретного APK используйте тег
исходников, SHA-256 и отпечаток сертификата из [описания выпуска](https://github.com/jerkgram/Jerkgram-Android/releases).
