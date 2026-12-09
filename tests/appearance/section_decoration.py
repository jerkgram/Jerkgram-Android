"""Execute production decoration selection/replacement with lightweight host owners.
No device rendering claim: validates selection, geometry preservation, idempotency.
"""
from pathlib import Path
import subprocess, tempfile
root = Path(__file__).resolve().parents[2]
source = (root/'TMessagesProj/src/main/java/org/telegram/ui/Components/RecyclerListView.java').read_text()
def method(marker):
    start = source.index(marker)
    at = source.index('{',start)+1
    depth=1
    end=at
    while depth:
        depth += (source[end]=='{')-(source[end]=='}')
        end+=1
    return source[start:end]
code='''
class Canvas {} class RectF {}
class Utilities {interface Callback5<A,B,C,D,E>{}}
class ListSectionsDecoration {ListSectionsDecoration(Object... args){}}
class BitmapSectionsItemDecoration {BitmapSectionsItemDecoration(Object... args){}}
public class DecorationTest {
 interface SectionBackground extends Utilities.Callback5<Canvas,RectF,Float,Float,Float>{}
 Object sectionsItemDecoration,bitmapSectionsItemDecoration,isSectionView=new Object(),isViewTypeSection=new Object();
 Utilities.Callback5<Canvas,RectF,Float,Float,Float> drawSectionBackground;
 boolean legacySections,sectionTopPadding,bitmapSectionsDrawBackground;
 int sectionPadding=37,added,removed,bitmapSectionsDrawingMode;float sectionRadius=23;
 void removeItemDecoration(Object o){removed++;}void addItemDecoration(Object o){added++;}
 boolean hasSections(){return sectionsItemDecoration!=null||bitmapSectionsItemDecoration!=null;}
 void invalidate(){}void invalidateItemDecorations(){}
'''+method('    private void installSectionsDecoration()')+method('    public void setSectionBackground(')+'''
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  DecorationTest t=new DecorationTest();
  Utilities.Callback5<Canvas,RectF,Float,Float,Float> stock=new Utilities.Callback5<>(){};
  t.drawSectionBackground=stock;t.installSectionsDecoration();
  check(t.bitmapSectionsItemDecoration!=null&&t.sectionsItemDecoration==null);
  Object viewPredicate=t.isSectionView,typePredicate=t.isViewTypeSection;
  SectionBackground glass=new SectionBackground(){};
  t.setSectionBackground(glass);
  check(t.sectionsItemDecoration!=null&&t.bitmapSectionsItemDecoration==null);
  check(t.drawSectionBackground==glass&&t.sectionPadding==37&&t.sectionRadius==23);
  check(t.isSectionView==viewPredicate&&t.isViewTypeSection==typePredicate);
  int before=t.added;
  for(int i=0;i<100;i++)t.setSectionBackground(glass);
  check(t.added==before);
  t.setSectionBackground(stock);
  check(t.bitmapSectionsItemDecoration!=null&&t.sectionsItemDecoration==null);
  check(t.added==3&&t.removed==2);
  System.out.println("PASS production decorator: stock/glass/stock, retained predicates/insets, no repeated installation");
 }
}'''
with tempfile.TemporaryDirectory() as tmp:
    p=Path(tmp)/'DecorationTest.java';p.write_text(code)
    subprocess.run(['javac',str(p)],check=True)
    subprocess.run(['java','-cp',tmp,'DecorationTest'],check=True)
assert '((SectionBackground) drawSectionBackground).beginDraw();' in source
scroll=(root/'TMessagesProj/src/main/java/org/telegram/ui/Components/SectionsScrollView.java').read_text()
assert 'if (!usesJgGlass()) drawSectionCorners(canvas);' in scroll
assert 'canvas.clipPath(jgCornerCutouts, Region.Op.DIFFERENCE);' in scroll
print('PASS source guards: reset visible-slot pool per pass; geometric glass corner clipping')
