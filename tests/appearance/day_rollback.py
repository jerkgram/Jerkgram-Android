"""Compare the restored day rendering against 17f97bbf; requires that local Git revision.
Checks production Java calls via Android shims, not device pixels or FPS.
"""
from pathlib import Path
import runpy, subprocess
root=Path(__file__).resolve().parents[2]
def baseline(path, old, new):
    return subprocess.check_output(['git','show','17f97bbf:'+path],cwd=root,text=True).replace(old,new)
for suite in ['messages_flow', 'gpu_flow']:
    ns=runpy.run_path(str(root/'tests/appearance'/f'{suite}.py'))
    put=ns['put']; work=ns['work']
    if suite=='messages_flow':
        put('org/telegram/ui/jerkgram/BaselineMaterial.java', baseline('TMessagesProj/src/main/java/org/telegram/ui/jerkgram/JgGlassEffect.java','JgGlassEffect','BaselineMaterial'))
        p=work/'android/graphics/Canvas.java';s=p.read_text().replace('public int color;', 'public java.util.ArrayList<String> calls=new java.util.ArrayList<>();public int color;').replace('if(p.style==Paint.Style.STROKE)', 'calls.add(p.style+":"+p.alpha+":"+(p.shader==null?p.color:p.shader.sample(y)));if(p.style==Paint.Style.STROKE)');p.write_text(s)
        put('DayCompare.java', '''import android.graphics.*;import org.telegram.ui.jerkgram.*;
public class DayCompare {public static void main(String[] a){int count=0;JgGlassEffect now=new JgGlassEffect();BaselineMaterial old=new BaselineMaterial();
for(boolean selected:new boolean[]{false,true})for(boolean ghost:new boolean[]{false,true})for(boolean outgoing:new boolean[]{false,true})for(int panel:new int[]{26,77,255})for(int bg:new int[]{0xff000000,0xffffffff,0xff806030})for(int size:new int[]{1,32,180,400})for(int y:new int[]{0,20,90}){
JgAppearance.panel=panel;Paint paint=new Paint(1);paint.setColor(outgoing?0xffd4e8cc:0xffeef3ff);Rect bounds=new Rect(0,0,200,size);Path path=new Path();Canvas actual=new Canvas(bg,y),expected=new Canvas(bg,y);
now.draw(actual,path,bounds,paint,false,ghost,selected,null,outgoing);old.draw(expected,path,bounds,paint,false,ghost,selected,null,outgoing);
if(actual.color!=expected.color||!actual.calls.equals(expected.calls))throw new AssertionError("day material mismatch");count++;}
System.out.println("PASS day rollback vs 17f97bbf: "+count+" material cases, exact paint operations/colors");}}
''')
    else:
        put('org/telegram/ui/jerkgram/BaselineRenderer.java',baseline('TMessagesProj/src/main/java/org/telegram/ui/jerkgram/JgMessageGlassRenderer.java','JgMessageGlassRenderer','BaselineRenderer'))
        p=work/'org/telegram/ui/Components/blur3/LiquidGlassEffect.java';s=p.read_text().replace('public int color;','public int color;public String params;').replace('color=tint;', 'color=tint;params=l+":"+t+":"+r+":"+b+":"+a+":"+c+":"+d+":"+e+":"+f+":"+g+":"+h;');p.write_text(s)
        p=work/'android/graphics/Canvas.java';s=p.read_text().replace('public boolean hardware=true;', 'public java.util.ArrayList<String> calls=new java.util.ArrayList<>();public boolean hardware=true;').replace('drawColor(int c){}','drawColor(int c){calls.add("color:"+c);}').replace('x+=a;y+=b;','x+=a;y+=b;calls.add("translate:"+a+":"+b);');p.write_text(s)
        put('DayCompare.java','''import android.graphics.*;import org.telegram.ui.jerkgram.*;import org.telegram.ui.Components.blur3.*;import org.telegram.ui.Components.blur3.source.*;
public class DayCompare {public static void main(String[] a){int count=0;
for(boolean selected:new boolean[]{false,true})for(boolean ghost:new boolean[]{false,true})for(boolean outgoing:new boolean[]{false,true})for(int size:new int[]{1,32,180,400}){
RenderNode.all.clear();LiquidGlassEffect.all.clear();JgMessageGlassRenderer now=new JgMessageGlassRenderer();BaselineRenderer old=new BaselineRenderer();BlurredBackgroundSource src=(c,l,t,r,b)->{};
Canvas c=new Canvas();Rect bounds=new Rect(10,20,200,20+size);Paint p=new Paint(1);Path path=new Path();int color=outgoing?0xffd4e8cc:0xffeef3ff;
now.draw(c,path,bounds,p,false,ghost,selected,outgoing,color,src,123,16);old.draw(c,path,bounds,p,false,ghost,selected,outgoing,color,src,123,16);
var n=LiquidGlassEffect.all.get(0);var o=LiquidGlassEffect.all.get(1);if(n.color!=o.color||!n.params.equals(o.params))throw new AssertionError("day GPU uniforms mismatch");
if(!RenderNode.all.get(0).canvas.calls.equals(RenderNode.all.get(2).canvas.calls))throw new AssertionError("day backdrop operations mismatch");now.release();old.release();count++;}
System.out.println("PASS day rollback vs 17f97bbf: "+count+" GPU-path cases, exact material/refraction uniforms and backdrop operations");}}
''')
    subprocess.run(['javac','-d',str(work/'classes')]+[str(p) for p in work.rglob('*.java')],check=True)
    subprocess.run(['java','-cp',str(work/'classes'),'DayCompare'],check=True)
