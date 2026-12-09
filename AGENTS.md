# Jerkgram Android source repository

- Do not start builds locally or in CI, monitor workflows, or retrieve build logs
  unless the owner explicitly revokes this standing restriction. Source and git
  inspection is allowed. Documented commands are for developers to run themselves.
- Keep the existing Telegram architecture and Jerkgram features and settings.
- APK module: `TMessagesProj_AppStandalone`; shared source: `TMessagesProj`.
- Mark Jerkgram Java changes with `// JG:`.
- Never commit API credentials, restored BuildVars.java, service configuration,
  private signing keys, `.cloud/`, `.local/`, device logs or APKs.
- Preserve the official signing-certificate pin. Self-builds use a separate
  application ID and explicit `-PJG_SELF_BUILD=true`; they cannot update official APKs.
- Preserve upstream copyright and third-party license notices.
- Separate source review from compilation, APK verification and device testing.
- Keep CI manual. A source publication is not proof that an APK was built from it.
