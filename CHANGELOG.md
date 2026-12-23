# Changelog

## 1.1.0 Stable · Build 4

- **[Winter](docs/WINTER.md)** — Preview snow and tiny planes on your wallpaper. Choose which screens show the effects and set their intensity independently.
- **Profile decorations** — Pick from the designs available to your account, customize individual profiles and tap a decoration to animate it. Double-tap to hide it for five seconds.
- **Local filtering** — Chat reaction counts and reaction lists follow local sender visibility rules when Telegram provides the sender.
- **Photo viewer and profiles** — Video controls stay out of still photos. Profile menus preserve the glass background.
- **Graphics quality** — Automatic mode adapts effects to available memory and frame times. You can also choose High, Balanced, Low or Emergency in Jerkgram settings.
- **Chat scrolling** — Long posts reuse text block offsets. The client skips translation checks for distant messages and reuses glass layers during scrolling when the background is unchanged.
- **Message bubbles** — Text keeps its background when a hardware layer is unavailable. Drawing a cached shadow no longer changes the message bounds.
- **Memory** — The client releases inactive image and media caches under memory pressure. Reducing effects temporarily keeps your saved graphics preference intact.
- **Local history** — Private chats can display locally retained messages after a history clear. The archive loads in pages and skips unchanged records.

See the [performance guide](docs/PERFORMANCE.md) for the comparison procedure and the limits of source-level checks.

## 1.0.0 Stable · Build 3

Based on Telegram for Android 13.4.0.

- Ghost Mode, local filtering, deleted message history and previous edits.
- Chat export in HTML and JSON with optional media and date filters.
- Configurable glass effects, profile and call backgrounds, and timestamps with seconds.
- File transfer controls, local translation and voice transcription.
- Independent [self-builds](BUILDING.md) with a separate application ID.
