# Changelog

## Jerkgram 1.0.0 Stable · Build 3 — source prepared, APK not published

The Android release name and number were approved by the owner on 2026-12-09.
Telegram base: **13.4.0**. This is a source changelog, not an announcement of a
verified APK release. The Stable label does not establish that device testing passed.

- Published the Android client on the Telegram 13.4.0 source base.
- Included current Jerkgram settings, Ghost controls, local retention/edit history,
  chat export to JSON/HTML, transfer controls and precise timestamp options.
- Included glass rendering/profile/call changes and local speech integrations.
- Reduced outgoing bubble-gradient cache churn and repeated blur bitmap work.
- Batched glass particles and coalesced repeated transform updates per frame.
- Reduced unnecessary archive/media scans, allocations and cache invalidations.
- Added a public self-build configuration using the developer's own API identity.
- Documented dependency revisions, native build recipes, licensing and release provenance.
- Replaced the temporary Ghost test label with the approved Android release metadata.

Performance gains and UI correctness have not been measured on a device for this
snapshot. See the performance audit for specific source changes and remaining checks.
