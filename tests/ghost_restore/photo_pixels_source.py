"""Source contracts for local photo recovery. No Android runtime or image decoder."""
from pathlib import Path

src = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main/java/org/telegram"
messenger = src / "messenger"
media = (messenger / "JgGhostMedia.java").read_text()
photo = (messenger / "JgGhostPhoto.java").read_text()
preview = (messenger / "JgGhostPreview.java").read_text()
receipt = (messenger / "JgReceivedMedia.java").read_text()
location = (messenger / "ImageLocation.java").read_text()
obj = (messenger / "MessageObject.java").read_text()
cell = (src / "ui/Cells/ChatMessageCell.java").read_text()

# Preserve an available display variant and never replace it with a smaller late receipt.
assert "Math.max(found.width, found.height) < 320" in receipt
assert receipt.index("bounds.outWidth * bounds.outHeight < photoPixels") < receipt.index("staged.renameTo(destination)")
assert "result.consider(new File(size.localPath))" in photo
assert "pixels > area" in photo
assert "result.pixels = pixels;" in preview and "area > pixels" in preview
assert "JgGhostPreview.betterInlinePhoto(message, bytes, photoPixels)" in media
assert "layoutSize.w = snapshot.mediaW" not in media and "layoutSize.h = snapshot.mediaH" not in media
assert "position.aspectRatio = messageObject.jgMediaW / (float) messageObject.jgMediaH" in obj
assert 'photoSize.localPath + ":" + photoSize.w + "x" + photoSize.h' in location
assert "return jgLocalPhotoKey != null ? jgLocalPhotoKey : Utilities.MD5(path)" in location

# No file probes or sticky transforms on recycled cells.
draw = cell.split("private boolean jgLocalPhoto(", 1)[1].split("boolean jgDrawRetainedImage(", 1)[0]
assert "message.jgDeleted && message.type == MessageObject.TYPE_PHOTO" in draw
assert "currentPhotoObject.localPath != null" in draw
assert "Math.min(1f, Math.min((width - 2 * inset) / sourceW, (height - 2 * inset) / sourceH))" in draw
assert "float w = sourceW * fit, h = sourceH * fit;" in draw
restore = draw.split("finally {", 1)[1]
assert "photoImage.setImageCoords(x, y, width, height)" in restore
assert "photoImage.setSideClip(inset)" in restore
assert "new File(" not in draw and "BitmapFactory" not in draw
assert "boolean drawn = jgDrawPhotoPixels(canvas);" in cell
print("PASS retained photo source contracts")
