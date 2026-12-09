# Changelog

## Unreleased — initial public Android source snapshot

This is a source changelog, not an announcement of a verified APK release.

- Published the Android client on the Telegram 13.4.0 source base.
- Included current Jerkgram settings, Ghost controls, local retention/edit history,
  chat export to JSON/HTML, transfer controls and precise timestamp options.
- Included glass rendering/profile/call changes and local speech integrations.
- Reduced outgoing bubble-gradient cache churn and repeated blur bitmap work.
- Batched glass particles and coalesced repeated transform updates per frame.
- Reduced unnecessary archive/media scans, allocations and cache invalidations.
- Added a public self-build configuration using the developer's own API identity.
- Documented dependency revisions, native build recipes, licensing and release provenance.

Performance gains and UI correctness have not been measured on a device for this
snapshot. See the performance audit for specific source changes and remaining checks.
