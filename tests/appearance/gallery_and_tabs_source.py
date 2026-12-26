"""Source contracts and geometry models only. No Android runtime or encoder."""
from itertools import product
from pathlib import Path
import struct

src = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main/java/org/telegram"
ui = src / "ui"
photo = (ui / "PhotoViewer.java").read_text()
crop = (ui / "JgRoundVideoCrop.java").read_text()
provider = (ui / "Components/ChatAttachAlertPhotoLayout.java").read_text()
sender = (src / "messenger/SendMessagesHelper.java").read_text()
tabs = (ui / "MainTabsActivity.java").read_text()
topics = (ui / "TopicsFragment.java").read_text()

assert "child == muteButton || child == jgRoundButton" in photo
assert "jgRoundCrop.touch(ev, touchSlop)" in photo
assert photo.count("jgRoundCrop.drawTransform(") == 2  # video and blur source
assert "JgRoundVideoCrop.MAX_MS / videoDuration" in photo
assert "jgRoundCrop.apply(videoEditedInfo)" in photo
assert "ChatObject.canSendRoundVideo(chat)" in photo and "user.voice_messages_forbidden" in photo
assert "public boolean supportsGalleryRoundVideo()" in provider
assert "video.roundVideo = true;" in crop and "video.muted = false;" in crop
assert "crop.transformWidth = crop.transformHeight = side" in crop
assert "start + MAX_MS * 1000L" in crop and "MAX_MS = 60_000" in crop
assert "attributeVideo.round_message = round;" in sender
assert "thumb = jgRoundThumbnail(thumb, videoEditedInfo.cropState)" in sender
assert "!round && !muted && groupMediaFinal" in sender
assert "JgAppearance.panelAlpha()" in topics and "canvas.drawColor(getThemedColor(Theme.key_windowBackgroundWhite))" not in topics

# The GLES renderer truncates its float product when setting the viewport.
def f32(value):
    return struct.unpack("f", struct.pack("f", value))[0]

assert "Math.nextUp(fraction)" in crop
for side in (360, 480):
    for length in range(side, side * 4 + 1):
        fraction = f32(side / length)
        if f32(length * fraction) < side:
            bits = struct.unpack("I", struct.pack("f", fraction))[0]
            fraction = struct.unpack("f", struct.pack("I", bits + 1))[0]
        assert int(f32(length * fraction)) == side

# Check both axes at each pan limit, including already cropped videos.
for (w, h), rotation, zoom, existing, sign in product(
        [(720, 1280), (1920, 1080), (480, 480)], [0, 90, 180, 270], [1, 2, 8], [1, .75], [-1, 1]):
    if rotation in (90, 270):
        w, h = h, w
    edge = min(w * existing, h)
    for source, visible in ((w, w * existing), (h, h)):
        shift = sign * (visible * zoom / edge - 1) / 2
        offset = shift * edge / (source * zoom)
        assert abs(offset) + edge / (2 * source * zoom) <= visible / (2 * source) + 1e-6

assert "optionalTabShown ? TABS_COUNT : TABS_COUNT - 1" in tabs
assert "tabsView.setJgTabPositions(jgTabPositions())" in tabs
assert "optionalTabShown && position == POSITION_NEWS_OR_CONTACTS" in tabs
for allowed, hide_news, hide_contacts, calls in product((False, True), repeat=4):
    news = allowed and not hide_news
    optional = news or not hide_contacts
    pages = {0: "chats", 2 if optional else 1: "calls" if calls else "settings", 3 if optional else 2: "profile"}
    if optional:
        pages[1] = "news" if news else "contacts"
    assert sorted(pages) == list(range(4 if optional else 3))
    assert not hide_news or "news" not in pages.values()
    assert not hide_contacts or "contacts" not in pages.values()
print("PASS gallery wiring, viewport rounding, pan bounds, topic tint and tab layout models")
