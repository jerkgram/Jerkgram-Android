"""Host regression for material replacement: preserve list geometry and draw ownership.
Not an Android screenshot or GPU test.
"""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / 'TMessagesProj/src/main/java/org/telegram/ui'

def block(s, marker):
    start = s.index(marker)
    end = s.index('{', start) + 1
    depth = 1
    while depth:
        depth += (s[end] == '{') - (s[end] == '}')
        end += 1
    return s[start:end]

recycler = (JAVA / 'Components/RecyclerListView.java').read_text()
glass = (JAVA / 'jerkgram/JgGlass.java').read_text()
surface = (JAVA / 'jerkgram/JgSettingsSurface.java').read_text()
apply = block(glass, '    public static SectionRenderer applySections(RecyclerListView list, BlurredBackgroundDrawableViewFactory factory,\n                                                Theme.ResourcesProvider provider, float radius)')
replace = block(recycler, '    public void setSectionBackground(')
with tempfile.TemporaryDirectory() as temp:
    d = Path(temp)
    code = '''
class Color { static int TRANSPARENT=0; }
class Canvas {} class RectF {}
class Utilities { interface Callback5<A,B,C,D,E>{} }
class AndroidUtilities { static int dp(int n){return n;} }
class Theme { static class ResourcesProvider {} }
class BlurredBackgroundDrawableViewFactory {}
class RecyclerListView {
 boolean sectioned; Object decoration=new Object(),predicate=new Object(); int padding=37, added,invalidations;
 Utilities.Callback5<Canvas,RectF,Float,Float,Float> drawSectionBackground;
 boolean hasSections(){return sectioned;} void invalidate(){invalidations++;}
 void installSectionsDecoration(){decoration=new Object();}
 void invalidateItemDecorations(){}
 void setBackgroundColor(int c){}
 void setSections(int p,float radius,boolean top,Utilities.Callback5<Canvas,RectF,Float,Float,Float> callback){
   sectioned=true; padding=p; added++; decoration=new Object();predicate=new Object();drawSectionBackground=callback;
 }
''' + replace + '''
}
public class GlassOwnershipTest {
 static class SectionRenderer implements Utilities.Callback5<Canvas,RectF,Float,Float,Float> {
 SectionRenderer(RecyclerListView l,BlurredBackgroundDrawableViewFactory f,Theme.ResourcesProvider p){} }
''' + apply + '''
 static void check(boolean value){if(!value)throw new AssertionError();}
 public static void main(String[] args){
   RecyclerListView list=new RecyclerListView(); list.sectioned=true;
   Object decoration=list.decoration,predicate=list.predicate;
   for(int i=0;i<50;i++) {
     SectionRenderer renderer=applySections(list,null,null,20);
     check(list.drawSectionBackground==renderer);
     Object installed=list.decoration; list.setSectionBackground(renderer); check(installed==list.decoration);
     check(list.decoration!=decoration && list.predicate==predicate && list.padding==37 && list.added==0);
   }
   RecyclerListView custom=new RecyclerListView();
   applySections(custom,null,null,20); applySections(custom,null,null,20);
   check(custom.added==1);
   System.out.println("PASS host: 50 material replacements preserve native grouping/insets; fresh custom list installs once");
 }
}
'''
    (d/'GlassOwnershipTest.java').write_text(code)
    subprocess.run(['javac',str(d/'GlassOwnershipTest.java')],check=True)
    subprocess.run(['java','-cp',temp,'GlassOwnershipTest'],check=True)
# Wiring guards are deliberately separate from executable host tests.
prepare=block(surface, '        private void prepare(View view)')
assert 'if (list.hasSections()) JgGlass.applySections' in prepare
sheet=(JAVA/'ActionBar/BottomSheet.java').read_text()
scrolling=(JAVA/'Components/BottomSheetWithRecyclerListView.java').read_text()
assert 'setBackground(drawsOwnSheetBackground() ? null : jgGlass)' in sheet
assert 'return !hasFixedSize;' in block(scrolling,'    protected boolean drawsOwnSheetBackground()')
assert 'jg_settings_bar_owner' in surface
assert 'if (!legacySections && !(drawSectionBackground instanceof SectionBackground))' in recycler
install=block(glass,'    public static void install(')
assert install.index('root.getTag(') < install.index('new JgProfileBackdrop')
node=(JAVA/'Components/blur3/drawable/BlurredBackgroundDrawable.java').read_text()
record=block(node[node.index('class ImplRenderNode'):], '        void record()')
assert record.count('c.save();') == record.count('c.restore();')
assert record.count('beginRecording(') == record.count('endRecording()')
assert 'Math.max(240' not in glass
print('PASS source guards: picker geometry, one sheet background owner, reattach marker, idempotent install, balanced recording')
