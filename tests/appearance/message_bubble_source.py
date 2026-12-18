"""Source and compositing checks only. No Android tooling or compilation."""
from pathlib import Path

ui = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main/java/org/telegram/ui"
drawable = (ui / "ActionBar/MessageDrawable.java").read_text()
renderer = (ui / "jerkgram/JgMessageGlassRenderer.java").read_text()
direct = (ui / "jerkgram/JgGlassEffect.java").read_text()

# The cell retains the native silhouette even if the GPU backdrop is later discarded.
body = renderer.split("boolean draw(Canvas canvas, Path shape, Rect bounds, int alpha", 1)[1]
body, backdrop = body.split("private boolean drawBackdrop(", 1)
assert "if (alpha == 0) return true;" in body
assert body.index("if (!drawBackdrop(") < body.index("canvas.drawPath(shape, overlay)")
assert "recording.drawRect(" not in backdrop and "Color.TRANSPARENT" in backdrop
assert "canvas.clipPath(shape)" in backdrop and "canvas.restoreToCount(save)" in backdrop
assert "if (!background.hasDisplayList()) return false;" in backdrop
assert "if (!surface.hasDisplayList()) return false;" in backdrop
assert renderer.index("if (!canvas.isHardwareAccelerated())") < renderer.index("release();")
assert "if (!rendered) jgGlassEffect.draw(" in drawable
assert "canvas.drawPath(path, fill)" in direct

# A shadow texture and the native cached fill must not resize a live message.
alpha = drawable.split("public void setAlpha(int alpha)", 1)[1].split("@Override", 1)[0]
assert "getBackgroundDrawable()" not in alpha
for method, result in (("getShadowDrawable", "shadowDrawable[idx]"), ("getBackgroundDrawable", "cached")):
    cache = drawable.split(f"public Drawable {method}()", 1)[1].split(f"return {result};", 1)[0]
    assert cache.index("backupRect.set(getBounds())") < cache.index("setBounds(")
    assert cache.index("finally {") < cache.index("setBounds(backupRect)")
assert "Theme.isCompactMode(jgActiveResources != null ? jgActiveResources : resourcesProvider)" in drawable
assert drawable.count("drawFullTop, this, rad, nearRad)") == 2
assert "owner.currentType" in drawable and "owner.isOut" in drawable and "path.isEmpty()" in drawable

# Check the two src-over weights for every possible transition/opacity pair.
assert "(opacity * alpha + 127) / 255" in body
assert "(alpha - tintAlpha) / (255f - tintAlpha)" in body
for alpha in range(256):
    for opacity in range(256):
        tint = (opacity * alpha + 127) // 255
        wall = (alpha - tint) / (255 - tint) if tint < alpha else 0
        assert 0 <= wall <= 1
        assert abs(tint + (255 - tint) * wall - alpha) < 1e-9
        assert abs(tint - opacity * alpha / 255) <= 0.5
print("PASS bubble source guards and 65,536 opacity pairs (math only)")
