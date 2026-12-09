"""Source-only guards: no javac, Gradle, APK, device, timing or energy measurements."""
from pathlib import Path
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[2]
java = root / "TMessagesProj/src/main/java/org/telegram"
def read(path):
    return (java / path).read_text()

watcher = read("ui/Components/chat/ViewPositionWatcher.java")
factory = read("ui/Components/blur3/BlurredBackgroundDrawableViewFactory.java")
assert "if (count == null) observer.addOnPreDrawListener(this)" in watcher
assert "multiwindow && !windowWatches.containsKey(view)" in watcher
assert "for (ViewOnPreDraw watch : windowWatches.values()) watch.destroy()" in watcher
assert "private final WeakReference<View> view" in watcher
assert "if (!t.listener.isAlive())" in watcher
assert "t.listener.onPositionChanged(view, new RectF" not in watcher
assert "WeakReference<BlurredBackgroundDrawable> drawableRef" in factory
assert "boolean isAlive() { return drawableRef.get() != null; }" in factory
assert "drawable.setSourceOffset(pos.left, pos.top)" not in factory

source = read("utils/glass/source/GlassSourceRenderNode.java")
popup = read("ui/jerkgram/JgPopupBackdrop.java")
profile = read("ui/jerkgram/JgProfileBackdrop.java")
assert "private int recordingDownsample = 1" in source  # upstream opt-out stays native
assert "beginRecording(recordingSize(width), recordingSize(height))" in source
assert "recordingCanvas.scale(1f / recordingDownsample, 1f / recordingDownsample)" in source
assert "canvas.scale(recordingDownsample, recordingDownsample)" in source
assert "radius / recordingDownsample, radius / recordingDownsample" in source
assert "if (recordingDownsample != 1) return recordingDownsample" in source
assert "source.setRecordingDownsample(4)" in popup
assert "source.discardDisplayList()" in popup
assert "if (previous.content == content) return previous" in popup
assert "recorded = false;" in popup
assert "factory.attachment = attachment" in popup
assert "content.getWindowVisibility() != View.VISIBLE" in popup
assert "node.setRecordingDownsample(useBlur ? 4 : 1)" in profile
assert "if (node != null) node.discardDisplayList()" in profile
assert "finally {\n                node.endRecording();" in profile

touch = read("ui/Components/blur3/LiquidTouch.java")
assert "Gesture gesture = (Gesture) root.getTag(key)" in touch
assert touch.count("collect(root, event.getX(), event.getY(), gesture)") == 1
assert touch.index("if (action == MotionEvent.ACTION_DOWN)") < touch.index("collect(root,")
assert "target.getRootView() != root.getRootView()" in touch
assert "target.transformMatrixToLocal(gesture.transform)" in touch
assert "MotionEvent.ACTION_POINTER_DOWN) gesture.targets.clear()" in touch
assert "new android.graphics.Matrix()" not in touch.split("public static void dispatch", 1)[1]
ids = ET.parse(root / "TMessagesProj/src/main/res/values/ids.xml")
assert len(ids.findall(".//item[@name='jg_liquid_gesture']")) == 1
print("PASS source guards: unique window observers, weak owners, no scroll RectF allocation, reduced backdrop grid, detach cleanup and gesture target cache")
print("NOT measured: FPS, GPU time, allocations on device, temperature, or cause of reported crash")
