"""Exercise the production caption guard and parent's restore with a stateful Canvas shim.
This reproduces a real save-stack leak; it does not render Android pixels.
"""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
cell_path = 'TMessagesProj/src/main/java/org/telegram/ui/Cells/ChatMessageCell.java'
parent_path = 'TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java'
old_cell = subprocess.check_output(['git', 'show', '4cd7b72a:' + cell_path], cwd=root, text=True)
cell = (root / cell_path).read_text()
parent = (root / parent_path).read_text()


def guard(source):
    start = source.index('    private void drawCaptionLayout(')
    start = source.index('        setupTextColors();', start)
    end = source.index('        float captionY =', start)
    return source[start:end]


parent_loop = parent[parent.index('                size = drawCaptionAfter.size();'):]
parent_loop = parent_loop[:parent_loop.index('                    drawCaptionAfter.clear();')]
save = next(line.strip() for line in parent_loop.splitlines() if ' = canvas.save();' in line)
restore = next(line.strip() for line in parent_loop.splitlines() if 'canvas.restoreToCount(' in line)
work = Path(tempfile.mkdtemp(prefix='jg-album-canvas-'))
source = '''import java.util.*;
public class AlbumCanvasTest {
static class Canvas {
 static class State {float x,y,sx=1,sy=1;int clip=7;State copy(){State t=new State();t.x=x;t.y=y;t.sx=sx;t.sy=sy;t.clip=clip;return t;}}
 State current=new State();ArrayList<State> stack=new ArrayList<>();int getSaveCount(){return stack.size()+1;}
 int save(){int count=getSaveCount();stack.add(current.copy());return count;}
 void restore(){current=stack.remove(stack.size()-1);}void restoreToCount(int count){while(getSaveCount()>count)restore();}
 void translate(float x,float y){current.x+=x;current.y+=y;}void clip(){current.clip++;}
}
static class Transition {float captionEnterProgress;}
static class Group {Transition transitionParams=new Transition();}
static class Cell {
 Group currentMessagesGroup=new Group();void setupTextColors(){}
 void oldCaption(Canvas canvas,float alpha){OLD_GUARD canvas.translate(20,30);canvas.clip();canvas.restore();}
 void caption(Canvas canvas,float alpha){NEW_GUARD canvas.translate(20,30);canvas.clip();canvas.restore();}
}
static void drawParent(Canvas canvas,Cell cell,float progress,boolean old,boolean contain){
 cell.currentMessagesGroup.transitionParams.captionEnterProgress=progress;
 SAVE
 canvas.translate(40,300);canvas.clip();
 if(old)cell.oldCaption(canvas,1);else cell.caption(canvas,1);
 if(contain){RESTORE}else canvas.restore();
}
static boolean pristine(Canvas c){return c.getSaveCount()==1&&c.current.x==0&&c.current.y==0&&c.current.clip==7;}
static void check(boolean b){if(!b)throw new AssertionError();}
public static void main(String[] args){
 Canvas broken=new Canvas();Cell cell=new Cell();drawParent(broken,cell,0,true,false);
 check(!pristine(broken)&&broken.current.x==40&&broken.current.y==300); // Original code reproduces the leak.
 Canvas fixed=new Canvas();for(int frame=0;frame<200;frame++)for(float progress:new float[]{0,.001f,.5f,1}){
  drawParent(fixed,cell,progress,false,false);check(pristine(fixed)); // Cell fix alone balances its early return.
  drawParent(fixed,cell,progress,false,true);check(pristine(fixed));
 }
 Canvas contained=new Canvas();drawParent(contained,cell,0,true,true);check(pristine(contained)); // Parent also contains a leaking child.
 System.out.println("PASS: original album caption leaks parent translation/clip; fixed zero/partial/full-progress frames and parent containment preserve Canvas state");
}}
'''.replace('OLD_GUARD', guard(old_cell)).replace('NEW_GUARD', guard(cell)).replace('SAVE', save).replace('RESTORE', restore)
(work / 'AlbumCanvasTest.java').write_text(source)
subprocess.run(['javac', '-d', str(work), str(work / 'AlbumCanvasTest.java')], check=True)
subprocess.run(['java', '-cp', str(work), 'AlbumCanvasTest'], check=True)
