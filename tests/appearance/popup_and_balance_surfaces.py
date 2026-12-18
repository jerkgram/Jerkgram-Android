"""Source regression guards only; does not render Android UI or compile shaders."""
from pathlib import Path
import xml.etree.ElementTree as ET
root = Path(__file__).resolve().parents[2]
ui = root / 'TMessagesProj/src/main/java/org/telegram/ui'
menu = (ui / 'ActionBar/ActionBarMenuItem.java').read_text()
options = (ui / 'Components/ItemOptions.java').read_text()
capture = (ui / 'jerkgram/JgPopupBackdrop.java').read_text()
header = (ui / 'GradientHeaderActivity.java').read_text()
surface = (ui / 'jerkgram/JgSettingsSurface.java').read_text()
assert 'JgPopupBackdrop.bind(popupLayout,' in menu
assert options.index('JgPopupBackdrop.bind(layout, fragment)') < options.index('actionBarPopupWindow.showAtLocation(')
assert 'panel.setTag(bindingTag, null)' in capture
assert 'previous.dispose()' in capture
assert 'existing instanceof PopupFactory' in capture
assert 'observer.removeOnPreDrawListener(this)' in capture
assert 'content.removeOnAttachStateChangeListener(this)' in capture
assert 'capture.remove(panel)' in capture
assert 'getCurrentVisibleFragment()' in capture
assert 'whiteBackground && !jgBackdrop' in header
assert 'if (!jgBackdrop && !usesActionBarFadeBackground())' in header
assert 'StarsIntroActivity' in surface and 'TONIntroActivity' in surface
ET.parse(root / 'TMessagesProj/src/main/res/values/ids.xml')
print('PASS menu routing, repeat-open cleanup, balance background OFF fallback and IDs XML source guards; runtime NOT tested')
# Custom sheet painters must not paint over a second, full-height View background.
sheet = (ui / 'ActionBar/BottomSheet.java').read_text()
report = (ui / 'ReportBottomSheet.java').read_text()
call = (ui / 'GroupCallActivity.java').read_text()
editor = (ui / 'jerkgram/JgBalanceEditorFragment.java').read_text()
assert 'drawJgGlassBackground(canvas, AndroidUtilities.rectTmp, r)' in report
assert 'drawsOwnSheetBackground() { return true; }' in report
assert 'drawsOwnSheetBackground() { return true; }' in call
assert 'progressToFullscreenMode != 0) return listViewBackgroundPaint' in call
assert 'drawRoundRect(rect, dp(13), dp(13), jgParticipantBackground())' in call
assert 'attachedFragment != null ? attachedFragment :' in sheet
assert 'if (p == content) {' in capture and 'release();' in capture.split('if (p == content) {')[1].split('return false;')[0]
assert 'if (view == content) return null' in capture
assert 'UItem.asCustom(preview, 100)' in editor
assert 'Theme.getSelectorDrawable(!JgAppearance.enabled())' in editor
print('PASS custom sheet ownership, video fallback, capture recursion and editor preview source guards')

assert 'if (panel.isAttachedToWindow()) attachment.onViewAttachedToWindow(panel)' in capture
assert 'panelObserver.addOnPreDrawListener(firstFrame)' in capture
assert 'panelObserver.removeOnPreDrawListener(firstFrame)' in capture
assert 'return super.create(view, provider, true, liquid)' in capture
assert 'View root = content.getRootView();' in capture and 'panel.getRootView() != root' in capture
assert 'JgGlass.dialog(jgProvider)' in sheet
assert 'drawJgGlassBackground(canvas, rect, dp(12) * rad)' in call
assert 'otherItem.setJgPopupSource(containerView, resourcesProvider)' in call
assert 'getBackgroundDrawable() instanceof org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable' in menu
about = (ui / 'Cells/AboutLinkCell.java').read_text()
manual_draw = about.split('public void draw(Canvas canvas)', 1)[1].split('private void drawText', 1)[0]
assert manual_draw.count('final int save = canvas.save()') == manual_draw.count('canvas.restoreToCount(save)') == 2
assert 'showMoreTextBackgroundView.getBottom(), android.graphics.Region.Op.DIFFERENCE)' in about
files = (ui / 'Components/ChatAttachAlertDocumentLayout.java').read_text()
assert 'JgPopupBackdrop.factory(parentAlert.getSheetContainer(), parentAlert.baseFragment)' in files
assert 'JgGlass.applySections(backgroundListView, factory, resourcesProvider)' in files
assert 'parentAlert.setJgDocumentHeader(null)' in files
header_glass = (root / 'TMessagesProj/src/main/java/org/telegram/utils/glass/BaseFragmentSimpleGlass.java').read_text()
assert header_glass.count('Blur3Utils.captureRelativeParent(backdropCapture, canvas, position, backdrop, contentView)') == 2
print('PASS source guards: first frame, screen coordinates, sheet material owner, More canvas/clip, file sections and header backdrop; no Android runtime execution')
