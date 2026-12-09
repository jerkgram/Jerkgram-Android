"""Execute the production default-theme wallpaper branch with theme factory doubles.
Checks returned drawable identity, day/night variant and animation phase, not pixels.
"""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
source = (root/'TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java').read_text()
start = source.index('private Drawable getBackgroundDrawableFromTheme(')
branch = source[source.index('if (chatTheme.showAsDefaultStub) {', start):].split('} else {', 1)[0] + '}'
work = Path(tempfile.mkdtemp(prefix='jg-default-wallpaper-'))
(work/'Test.java').write_text('''
public class Test {
static class Drawable {} static class Color {static int BLACK=0xff000000;}
static class ColorDrawable extends Drawable {ColorDrawable(int c){}}
static class SparseIntArray {}
static class Theme {
static Drawable expected;static int phase;static boolean dark;
static class ThemeInfo {} static class BackgroundDrawableSettings {Drawable wallpaper;}
static BackgroundDrawableSettings createBackgroundDrawable(ThemeInfo t,SparseIntArray c,String link,int p,boolean preview){
if(p!=phase||!link.equals(dark?"night":"day")||preview)throw new AssertionError();
BackgroundDrawableSettings settings=new BackgroundDrawableSettings();settings.wallpaper=expected;return settings;}}
static class EmojiThemes {
boolean showAsDefaultStub=true;static Theme.ThemeInfo getDefaultThemeInfo(boolean dark){if(dark!=Theme.dark)throw new AssertionError();return new Theme.ThemeInfo();}
SparseIntArray getPreviewColors(int account,int variant){if(account!=2||variant!=(Theme.dark?1:0))throw new AssertionError();return new SparseIntArray();}
String getWallpaperLink(int variant){return variant==1?"night":"day";}}
boolean isDark;int currentAccount=2;
Drawable run(EmojiThemes chatTheme,int prevPhase){Drawable drawable=null;
''' + branch + '''
return drawable;}
public static void main(String[] args){Test test=new Test();
for(boolean dark:new boolean[]{false,true,false,true})for(int phase:new int[]{0,3,7}){
Theme.dark=test.isDark=dark;Theme.phase=phase;Theme.expected=new Drawable();
if(test.run(new EmojiThemes(),phase)!=Theme.expected)throw new AssertionError("Theme wallpaper was replaced");}
System.out.println("PASS: default wallpaper preserves Telegram factory drawable across day/night and animation phases");}}
''')
subprocess.run(['javac', str(work/'Test.java')], check=True)
subprocess.run(['java', '-cp', str(work), 'Test'], check=True)
