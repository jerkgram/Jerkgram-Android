"""Source-only checks for profile menus, media controls, and scrolling glass."""
from pathlib import Path

ui = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main/java/org/telegram/ui"
photo = (ui / "PhotoViewer.java").read_text()
profile = (ui / "ProfileActivity.java").read_text()
chat = (ui / "ChatActivity.java").read_text()
glass = (ui / "jerkgram/JgMessageGlassRenderer.java").read_text()
panels = (ui / "Components/blur3/drawable/color/impl/BlurredBackgroundProviderImpl.java").read_text()

create = photo.split("private void createVideoControlsInterface()", 1)[1].split("containerView.addView(videoPlayerControlFrameLayout", 1)[0]
assert "videoPlayerControlVisible = false;" in create
assert "videoPlayerControlFrameLayout.setVisibility(View.GONE);" in create
assert "videoPlayerControlFrameLayout.setAlpha(0f);" in create
switch = photo.split("private void setImageIndex(int index, boolean init, boolean animateCaption, boolean force)", 1)[1]
assert "if (!isVideo && !isEmbedVideo" in switch
assert "setVideoPlayerControlVisible(false, false)" in switch.split("if (isVideo && videoPath != null)", 1)[0]
assert "setVideoPlayerControlVisible(!isCurrentVideo && !livePhoto, true)" in photo
assert "if (videoPlayerControlAnimator != animation) return;" in photo
assert "profileRowOptions(cell)" in profile and "setJgLiveBackdrop().setDrawScrim(false)" in profile
assert "setScrimViewBackground(listView.getClipBackground(" not in profile
assert panels.count("return chatPanelTint(isDark, blurred);") == 2

direct = glass.split("if (source != null && source.isPreBlurred() && alpha == 1f", 1)[1].split("if (background == null)", 1)[0]
assert "(scrolling || !allowLiquid)" in direct and "beginRecording(" not in direct
assert "canvas.clipPath(shape)" in direct and "canvas.translate(0, -originY)" in direct
assert "finally" in direct and "restoreToCount(save)" in direct
assert "return scrollingChatListView;" in chat and "if (restoreGlass)" in chat
assert "provider.isMessageGlassScrolling()" in (ui / "ActionBar/MessageDrawable.java").read_text()
print("PASS media control state, profile row menus, chat panel tint and scrolling source guards")
