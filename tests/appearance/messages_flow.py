"""Run the production glass material and shared-drawable identity scope on the host.
Graphics shims sample fill colors and count gradient allocations; this is not a GPU screenshot test.
"""
from pathlib import Path
import subprocess
import tempfile

repo = Path(__file__).resolve().parents[2]
source = repo / 'TMessagesProj/src/main/java'
work = Path(tempfile.mkdtemp(prefix='jg-message-glass-'))


def put(path, body):
    target = work / path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(body)


def method(text, marker):
    start = text.index(marker)
    end = text.index('{', start) + 1
    depth = 1
    while depth:
        depth += (text[end] == '{') - (text[end] == '}')
        end += 1
    return text[start:end]


put('org/telegram/ui/jerkgram/JgGlassEffect.java',
    (source / 'org/telegram/ui/jerkgram/JgGlassEffect.java').read_text())
put('org/telegram/ui/jerkgram/JgAppearance.java', '''package org.telegram.ui.jerkgram;
public class JgAppearance {public static int panel=77;public static int panelAlpha(){return panel;}}''')
put('org/telegram/messenger/AndroidUtilities.java', '''package org.telegram.messenger;
public class AndroidUtilities {public static float dpf2(float n){return n;}}''')
put('androidx/core/graphics/ColorUtils.java', '''package androidx.core.graphics;public class ColorUtils {
public static int blendARGB(int a,int b,float t){int c=0;for(int s=0;s<=24;s+=8)c|=Math.round(((a>>>s)&255)*(1-t)+((b>>>s)&255)*t)<<s;return c;}}''')
put('android/graphics/Color.java', '''package android.graphics;public class Color {
public static final int BLACK=0xff000000,WHITE=0xffffffff,TRANSPARENT=0;
public static int argb(int a,int r,int g,int b){return a<<24|r<<16|g<<8|b;}}''')
put('android/graphics/Rect.java', '''package android.graphics;public class Rect {
public int left,top,right,bottom;public Rect(){}public Rect(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;}
public void set(Rect r){left=r.left;top=r.top;right=r.right;bottom=r.bottom;}
public int height(){return bottom-top;}public boolean equals(Object o){if(!(o instanceof Rect))return false;
Rect r=(Rect)o;return left==r.left&&top==r.top&&right==r.right&&bottom==r.bottom;}}''')
put('android/graphics/Shader.java', '''package android.graphics;public class Shader {
public enum TileMode {CLAMP} public int sample(float y){return 0;}}''')
put('android/graphics/LinearGradient.java', '''package android.graphics;public class LinearGradient extends Shader {
public static int allocations;final float top,bottom;final int a,b;
public LinearGradient(float x1,float y1,float x2,float y2,int c1,int c2,TileMode m){allocations++;top=y1;bottom=y2;a=c1;b=c2;}
public int sample(float y){float t=Math.max(0,Math.min(1,(y-top)/(bottom-top)));int c=0;
for(int s=0;s<=24;s+=8){int n=Math.round(((a>>>s)&255)*(1-t)+((b>>>s)&255)*t);c|=n<<s;}return c;}}''')
put('android/graphics/Paint.java', '''package android.graphics;public class Paint {
public static final int ANTI_ALIAS_FLAG=1;public enum Style {FILL,STROKE}
public int color=0xff000000,alpha=255;public Shader shader;public Style style=Style.FILL;
public Paint(int flags){}public void set(Paint p){color=p.color;alpha=p.alpha;shader=p.shader;style=p.style;}
public void setColor(int c){color=c;alpha=c>>>24;}public int getColor(){return color;}
public void setAlpha(int a){alpha=a;}public int getAlpha(){return alpha;}
public void setShader(Shader s){shader=s;}public Shader getShader(){return shader;}
public void setStyle(Style s){style=s;}public void setStrokeWidth(float n){}
}''')
put('android/graphics/Path.java', 'package android.graphics;public class Path {}')
put('android/graphics/Canvas.java', '''package android.graphics;public class Canvas {
public int color;public float y;public int fills,strokes;
public Canvas(int c,float sampleY){color=c;y=sampleY;}
public void drawPath(Path path,Paint p){if(p.style==Paint.Style.STROKE){strokes++;return;}fills++;
int s=p.shader==null?p.color:p.shader.sample(y);float a=(p.shader==null?255:s>>>24)/255f*p.alpha/255f;
int result=0xff000000;for(int shift=0;shift<=16;shift+=8){int n=Math.round(((s>>>shift)&255)*a+((color>>>shift)&255)*(1-a));result|=n<<shift;}color=result;}
}''')
drawable_source = (source / 'org/telegram/ui/ActionBar/MessageDrawable.java').read_text()
scoper = method(drawable_source, '    public void drawForMessage(') + method(drawable_source, '    public void drawForMessage(Canvas canvas, PathDrawParams params, boolean ghost,')
put('org/telegram/ui/jerkgram/JgMessageGlassRenderer.java', 'package org.telegram.ui.jerkgram;public class JgMessageGlassRenderer {}')
put('ScopeTest.java', '''import android.graphics.Canvas;
class Theme {interface ResourcesProvider {}}
class MessageDrawable {
boolean jgGhost,seen,seenCrossfade,fail;MessageDrawable crossfadeFromDrawable;Runnable callback;
org.telegram.ui.jerkgram.JgMessageGlassRenderer jgActiveRenderer;Theme.ResourcesProvider jgActiveResources;
static class PathDrawParams {}
PathDrawParams pathDrawCacheParams;
void draw(Canvas c){seen=jgGhost;seenCrossfade=crossfadeFromDrawable!=null&&crossfadeFromDrawable.jgGhost;
if(callback!=null){Runnable r=callback;callback=null;r.run();}if(fail)throw new IllegalStateException();}
''' + scoper + '''}
public class ScopeTest {
static void check(boolean b){if(!b)throw new AssertionError();}
public static void main(String[] args){MessageDrawable shared=new MessageDrawable(),fade=new MessageDrawable();shared.crossfadeFromDrawable=fade;
MessageDrawable.PathDrawParams original=new MessageDrawable.PathDrawParams();shared.pathDrawCacheParams=original;
shared.drawForMessage(null,new MessageDrawable.PathDrawParams(),true);check(shared.pathDrawCacheParams==original);check(shared.seen&&shared.seenCrossfade&&!shared.jgGhost&&!fade.jgGhost);
shared.drawForMessage(null,null,false);check(!shared.seen&&!shared.seenCrossfade);fade.jgGhost=true;
shared.callback=()->{check(shared.jgGhost&&fade.jgGhost);shared.drawForMessage(null,null,false);check(shared.jgGhost&&fade.jgGhost);};
shared.drawForMessage(null,null,true);check(!shared.jgGhost&&fade.jgGhost);
var owned=new org.telegram.ui.jerkgram.JgMessageGlassRenderer();var context=new Theme.ResourcesProvider(){};
shared.callback=()->{check(shared.jgActiveRenderer==owned&&shared.jgActiveResources==context&&fade.jgActiveRenderer==null&&fade.jgActiveResources==context);};
shared.drawForMessage(null,null,true,owned,context);check(shared.jgActiveRenderer==null&&shared.jgActiveResources==null&&fade.jgActiveResources==null);
shared.fail=true;try{shared.drawForMessage(null,null,true,owned,context);throw new AssertionError();}catch(IllegalStateException expected){}
check(!shared.jgGhost&&fade.jgGhost&&shared.pathDrawCacheParams==original&&fade.pathDrawCacheParams==null&&shared.jgActiveRenderer==null&&shared.jgActiveResources==null&&fade.jgActiveResources==null);System.out.println("PASS: production shared drawable scope restores identity after ghost/normal reuse, nested draws, crossfade and exceptions");}}
''')
put('MaterialTest.java', '''import android.graphics.*;import org.telegram.ui.jerkgram.*;
public class MaterialTest {
static void check(boolean b){if(!b)throw new AssertionError();}
static int light(int c){return ((c>>16)&255)+((c>>8)&255)+(c&255);}
public static void main(String[] args){JgGlassEffect material=new JgGlassEffect();Rect bounds=new Rect(0,0,200,100);Path path=new Path();Paint nativeFill=new Paint(1);
for(boolean dark:new boolean[]{false,true})for(boolean selected:new boolean[]{false,true})for(int panel:new int[]{26,77,255})for(int backdrop:new int[]{Color.BLACK,Color.WHITE,0xff806030}){
JgAppearance.panel=panel;nativeFill.setColor(dark?0xff303948:0xffd4e8cc);
Canvas normal=new Canvas(backdrop,70),ghost=new Canvas(backdrop,70);material.draw(normal,path,bounds,nativeFill,dark,false,selected,null);material.draw(ghost,path,bounds,nativeFill,dark,true,selected,null);
check(light(ghost.color)<light(normal.color)); if(dark&&backdrop==Color.BLACK)check(light(normal.color)>90);check(normal.fills==(dark?1:2)&&ghost.fills==(dark?1:3)&&normal.strokes==1&&ghost.strokes==1);
check(nativeFill.getAlpha()==255&&nativeFill.getShader()==null);
}
JgAppearance.panel=77;nativeFill.setColor(0xff526272);material.draw(new Canvas(Color.BLACK,10),path,bounds,nativeFill,true,false,false,null);
int allocations=LinearGradient.allocations;for(int n=0;n<1000;n++)material.draw(new Canvas(Color.BLACK,10),path,bounds,nativeFill,true,false,false,null);
check(allocations==LinearGradient.allocations);Canvas top=new Canvas(Color.BLACK,0),bottom=new Canvas(Color.BLACK,90);
material.draw(top,path,bounds,nativeFill,true,false,false,null);material.draw(bottom,path,bounds,nativeFill,true,false,false,null);check(light(top.color)==light(bottom.color)); // Night panels have no artificial black sheen.
// An already blurred wallpaper must mask the original sharp backdrop, without mutating the borrowed paint.
Paint cached=new Paint(1);cached.setShader(new LinearGradient(0,0,0,100,0xff403020,0xff403020,Shader.TileMode.CLAMP));cached.setAlpha(197);
Canvas sharpLight=new Canvas(Color.WHITE,70),sharpDark=new Canvas(Color.BLACK,70);
material.draw(sharpLight,path,bounds,nativeFill,true,false,false,cached);material.draw(sharpDark,path,bounds,nativeFill,true,false,false,cached);
check(sharpLight.color==sharpDark.color&&cached.getAlpha()==197&&cached.getShader()!=null);
nativeFill.setAlpha(0);Canvas transparent=new Canvas(0xff987654,50);material.draw(transparent,path,bounds,nativeFill,false,true,false,cached);check(transparent.color==0xff987654);
System.out.println("PASS: production material makes ghosts darker in both themes/selection states over dark/light/color backdrops; cached backdrop masks sharp wallpaper; specular sheen, alpha, immutable borrowed paints and gradient reuse");}}
''')
subprocess.run(['javac', '-d', str(work / 'classes')] + [str(p) for p in work.rglob('*.java')], check=True)
for entry in ['MaterialTest', 'ScopeTest']:
    subprocess.run(['java', '-cp', str(work / 'classes'), entry], check=True)
