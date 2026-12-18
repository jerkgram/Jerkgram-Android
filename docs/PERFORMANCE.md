# Performance and graphics

## Graphics quality

Open **Jerkgram → Appearance → Graphics quality**. Automatic mode chooses a
starting level from the device's memory, CPU and Android version. You can
also select one of the four levels manually.

| Level | Backdrop sampling step | Animated glass |
| --- | --- | --- |
| High | 4 | Enabled on supported hardware |
| Balanced | 6 | Enabled on supported hardware |
| Low | 8 | Reduced to static effects |
| Emergency | 8 | Minimal rendering path |

The sampling step applies to backdrops that use the shared quality policy.
Actual effects also depend on hardware acceleration, OS support and the
availability of a background source. The client keeps the message shape and
tint if it cannot draw a hardware backdrop.

[JgPerformance](../TMessagesProj/src/main/java/org/telegram/messenger/JgPerformance.java)
samples frame metrics on hardware-accelerated windows from Android 7.0.
Automatic mode evaluates groups of 90 frames, stepping down after two slow
groups and recovering after six smooth groups. Memory pressure can temporarily
lower any selected level. The saved preference survives these changes.

## Source checks

Run these checks individually from the repository root with Python 3.
They inspect source code, compare geometry and alpha calculations, and exercise
archive queries in an in-memory SQLite database.

```sh
python3 tests/appearance/channel_scroll_source.py
python3 tests/appearance/message_bubble_source.py
python3 tests/appearance/glass_performance_source.py
python3 tests/appearance/popup_snapshot.py
python3 tests/appearance/popup_and_balance_surfaces.py
python3 tests/received_archive/ghost_pages.py
```

These checks cannot establish frame rates, memory use or visual correctness
on a device.

## Compare two installed versions

Use a test account with the same long posts, albums and local history in both
runs. Keep the device, display refresh rate, wallpaper, network and graphics
quality fixed. Allow the device to cool and warm the media cache before each
recording.

The optional [Perfetto helper](../scripts/profile-jerkgram.sh) records one
minute over ADB for the official package `com.jerkgram.android`. Run it once
with the `baseline` argument and once with `candidate` on the corresponding
installed versions. For an independent build, select the self-build package
in Perfetto instead.

| Time | Action |
| --- | --- |
| 0–10 s | Leave the chat list idle. |
| 10–30 s | Scroll through a channel with long posts and photo albums. |
| 30–45 s | Switch between two chats with archived messages and open a popup. |
| 45–55 s | Open a profile, return to the chat and show the keyboard. |
| 55–60 s | Leave the screen idle. |

Compare missed frame deadlines, UI and render thread work, process memory
and thermal state. Check for missing text backgrounds and displaced captions
on a patterned wallpaper. Repeat on a low-memory device and report the device,
source revisions and the range of measurements. Keep raw traces private.
