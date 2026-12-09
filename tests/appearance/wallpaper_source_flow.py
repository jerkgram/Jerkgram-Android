"""Execute production bubble source selection: native black navbar source uses album path."""
from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java').read_text()
start=s.index('public BlurredBackgroundSource getMessageGlassSource()');end=s.index('{',start)+1;depth=1
while depth:
    depth+=(s[end]=='{')-(s[end]=='}');end+=1
w=Path(tempfile.mkdtemp(prefix='jg-bubble-source-'))
(w/'Test.java').write_text('''public class Test {
interface BlurredBackgroundSource {}static class BlurredBackgroundSourceColor implements BlurredBackgroundSource {}
static class BitmapSource implements BlurredBackgroundSource {}
static class BlurredBackgroundSourceWrapped implements BlurredBackgroundSource {BlurredBackgroundSource source;BlurredBackgroundSource getSource(){return source;}}
BlurredBackgroundSourceWrapped navbarContentSourceWallpaper=new BlurredBackgroundSourceWrapped();
''' + s[start:end] + '''
static void check(boolean value){if(!value)throw new AssertionError();}
public static void main(String[] args){Test t=new Test();check(t.getMessageGlassSource()==null);
t.navbarContentSourceWallpaper.source=new BitmapSource();check(t.getMessageGlassSource()==t.navbarContentSourceWallpaper);
t.navbarContentSourceWallpaper.source=new BlurredBackgroundSourceColor();check(t.getMessageGlassSource()==null);
BlurredBackgroundSourceWrapped nested=new BlurredBackgroundSourceWrapped();t.navbarContentSourceWallpaper.source=nested;
check(t.getMessageGlassSource()==null);nested.source=new BlurredBackgroundSourceColor();check(t.getMessageGlassSource()==null);
nested.source=new BitmapSource();check(t.getMessageGlassSource()==t.navbarContentSourceWallpaper);
System.out.println("PASS: solid/missing/nested wallpaper sources fall back to album material; bitmap GPU route remains unchanged");}}
''')
subprocess.run(['javac',str(w/'Test.java')],check=True)
subprocess.run(['java','-cp',str(w),'Test'],check=True)
