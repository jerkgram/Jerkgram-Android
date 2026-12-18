# Contributing to Jerkgram for Android

## Report a problem

Include the Jerkgram version or Git commit, Android version, device model,
steps to reproduce, expected result and actual result. For a rendering issue,
also mention the theme, graphics quality and whether the problem survives
reopening the chat. The [performance guide](docs/PERFORMANCE.md) describes
repeatable scrolling and memory checks.

Use a test account and redact names, messages, phone numbers and identifiers.
Keep raw traces, chat exports, databases, tokens and signing material private.

## Submit a change

1. Start from the current `main` branch with submodules initialized. Follow
   the [build guide](BUILDING.md) for an independent developer configuration.
2. Keep changes focused. Preserve existing settings, account separation and
   on-device history. Include a migration for any persistent schema changes.
3. Update English and Russian strings together. Preserve upstream copyright
   and [third-party notices](THIRD_PARTY_NOTICES.md).
4. Describe the affected screens and how to reproduce the original problem.
   List source checks, builds and device tests separately. Flag anything still
   unverified.

Use your own API identity and signing key for local development. Keep the
official certificate pin unchanged. Distribution builds and
[release verification](docs/RELEASING.md) are maintainer tasks.
