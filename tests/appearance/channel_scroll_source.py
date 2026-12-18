"""Source-only guards and a differential model for long channel posts. No Android execution."""
from itertools import product
from pathlib import Path

root = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main/java/org/telegram"
cell = (root / "ui/Cells/ChatMessageCell.java").read_text()
chat = (root / "ui/ChatActivity.java").read_text()
glass = (root / "ui/jerkgram/JgMessageGlassRenderer.java").read_text()
layers = (root / "ui/Components/blur3/DownscaleScrollableNoiseSuppressor.java").read_text()
sources = (root / "ui/Components/chat/WallpaperBitmapProvider.java").read_text()

visible = cell.split("public void setVisiblePart(", 1)[1].split("if (lastVisibleBlockNum", 1)[0]
assert ".textYOffset(" not in visible
assert "if (a + 1 < count && nextY <= p) continue;" in visible
assert cell.count("nextBlockY += block.padTop + blockHeight + block.padBottom;") == 2
assert "block.textYOffset(textLayoutBlocks, transitionParams)" not in cell
assert "updateSpoilerBlocks(captionLayout.textLayoutBlocks, captionY" in cell

# Old search chooses the last block starting at or before top. Intersection is inclusive.
def original(heights, top, bottom):
    offsets = [sum(heights[:i]) for i in range(len(heights))]
    start = max((i for i, y in enumerate(offsets) if y <= top), default=0)
    return [i for i in range(start, len(heights))
            if offsets[i] + heights[i] >= top and offsets[i] <= bottom]


def linear(heights, top, bottom):
    result = []
    end = 0
    for i, height in enumerate(heights):
        y = end
        end += height
        if i + 1 < len(heights) and end <= top:
            continue
        if y <= bottom and end >= top:
            result.append(i)
        elif y > top:
            break
    return result


cases = 0
for n in range(6):
    for heights in product((0, 1, 7), repeat=n):
        for top in range(-2, sum(heights) + 3):
            for height in (0, 1, 6, 32):
                assert linear(heights, top, top + height) == original(heights, top, top + height)
                cases += 1

capture = chat.split("private void drawListImpl(", 1)[1].split("private final IBlur3Capture", 1)[0]
assert capture.count("chatListView.drawChild(") == 1
assert ".drawOutboundsContent(" not in capture
assert "cell.getCurrentMessagesGroup() != null && cell.drawBackgroundInParent()" in capture
assert "!positionF.intersects(" in chat and "!tmpRectF2.intersect(" in chat
engine = (root / "utils/glass/GlassEngine.java").read_text()
lens = (root / "ui/Components/blur3/drawable/BlurredBackgroundDrawable.java").read_text()
source = (root / "utils/glass/source/GlassSourceRenderNode.java").read_text()
assert engine.index("glassInvalidationListener.onGlassInvalidated(flags)") < engine.index("!state.drawable.canReuseOnScroll()")
assert "flags == FLAG_INVALIDATED_SCROLL && !state.invalidated" in engine
assert "hasRetainedScrollNodes()" in lens and "!((ImplRenderNode) renderNodeImpl).invalidated" in lens
assert "setScrollableNoiseSuppressor(scrollableNoiseSuppressor, index, false)" in source
assert "part.renderNode.discardDisplayList()" in layers and "part.renderNodesForBlur.discardContents()" in layers
assert "renderNodeDownsampled[0].beginRecording(" not in layers
assert "if (!allowNoiseSuppress) return;" in layers
assert "finally {\n                endRecordingRect(complete);" in layers
assert "lastBitmap != bitmap || generation != lastGeneration" in glass
assert "x != lastX || y != lastY || width != lastWidth || height != lastHeight" in glass
assert "!lastMatrix.equals(source.getMatrix())" in glass
assert "source.isPreBlurred() ? 0" in glass and "sourceBitmap.setBitmap(bitmap, true)" in sources
assert "RenderNode output = liquid != null ? surface : background;" in glass
assert "if (outputScale != 1) canvas.scale(outputScale, outputScale)" in glass
# Rounding must cover the last pixel of a post without stretching the image crop.
for w, h in product((1, 17, 253, 511, 512, 513, 1080, 1441), (30, 512, 1024, 2017, 2879)):
    area = w * h
    step = 1 if area <= 262144 else 2 if area <= 1048576 else 4
    for axis in (w, h):
        extent = (axis + step - 1) // step * step
        assert axis <= extent < axis + step

assert "if (!full && !nearby) continue;" in chat
assert "if (full || nearPart) controller.checkTranslation(part, nearPart);" in chat
assert "AndroidUtilities.cancelRunOnUIThread(checkTranslationRunnable)" in chat.split("public void onFragmentDestroy()", 1)[1].split("super.onFragmentDestroy()", 1)[0]
print(f"PASS: source guards and {cases} model comparisons for block visibility")
