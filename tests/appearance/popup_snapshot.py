"""Guard the account and overflow menus against sampling the activity into a bitmap."""
from pathlib import Path

ui = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main/java/org/telegram/ui"
options = (ui / "Components/ItemOptions.java").read_text()
for screen in ("MainTabsActivity", "DialogsActivity"):
    assert ".setJgLiveBackdrop()" in (ui / f"{screen}.java").read_text(), screen
assert "PixelCopy" not in options
setup = options.split("public ItemOptions setJgLiveBackdrop()", 1)[1].split("return this;", 1)[0]
assert "setBlur(false, false)" in setup and "applyJgGlass(lastLayout)" in setup
panel = options.split("if (jgLiveBackdrop &&", 1)[1].split("return;", 1)[0]
assert "panelAlpha()" in panel and "InsetDrawable(tint" in panel
dialogs = (ui / "DialogsActivity.java").read_text()
assert "options.setBlurBackground(iBlur3FactoryBlur" in dialogs
assert "jgPopupBounds.set(bounds)" in dialogs and "jgPopupBounds.setEmpty()" in dialogs
assert "iBlur3Positions.add(jgPopupBounds)" in dialogs and "regionCount++" in dialogs
assert "setDrawGlassTitle(!searching && searchProgress == 0f)" in dialogs
assert "R.drawable.msg_unarchive, getString(R.string.Unarchive)" in dialogs
assert "getMessagesController().addDialogToFolder(dialog.id, 0, -1, 0)" in dialogs
print("PASS source wiring: live popup capture region, tint fallback, search title, archive action")
