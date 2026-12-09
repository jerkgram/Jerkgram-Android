"""Production GPU-owner/lifecycle flow with RenderNode/Canvas shims, not a device/GPU render test."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
work = Path(tempfile.mkdtemp(prefix='jg-glass-gpu-'))
def put(name, text):
    p = work / name
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(text)
put('org/telegram/ui/jerkgram/JgMessageGlassRenderer.java', (root/'TMessagesProj/src/main/java/org/telegram/ui/jerkgram/JgMessageGlassRenderer.java').read_text())
put('android/os/Build.java', 'package android.os;public class Build {public static class VERSION {public static int SDK_INT=33;}}')
put('androidx/annotation/RequiresApi.java', 'package androidx.annotation;public @interface RequiresApi {int value();}')
put('android/graphics/Color.java', 'package android.graphics;public class Color {public static int WHITE=0xffffffff,BLACK=0xff000000;}')
put('android/graphics/Shader.java', 'package android.graphics;public class Shader {public enum TileMode {CLAMP}}')
put('android/graphics/Path.java', 'package android.graphics;public class Path {}')
put('android/graphics/Rect.java', '''package android.graphics;public class Rect {public int left,top,right,bottom;
public Rect(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;}public int width(){return right-left;}
public int height(){return bottom-top;}public boolean isEmpty(){return width()<=0||height()<=0;}}''')
put('android/graphics/Paint.java', '''package android.graphics;public class Paint {public static int ANTI_ALIAS_FLAG=1;public int color,alpha=255;
public Paint(int flags){}public int getAlpha(){return alpha;}public void setColor(int c){color=c;}public void setAlpha(int a){alpha=a;}}''')
put('android/graphics/Canvas.java', '''package android.graphics;public class Canvas {public boolean hardware=true;public float x,y;public int saves,clips,draws;
public java.util.ArrayList<RenderNode> nodes=new java.util.ArrayList<>();public boolean isHardwareAccelerated(){return hardware;}
public void drawColor(int c){}public void translate(float a,float b){x+=a;y+=b;}public void drawRect(int l,int t,int r,int b,Paint p){}
public void drawRenderNode(RenderNode n){nodes.add(n);draws++;}public int save(){saves++;return saves;}
public void clipPath(Path p){clips++;}public void restoreToCount(int n){saves=n-1;}}''')
put('android/graphics/RenderEffect.java', '''package android.graphics;public class RenderEffect {public static int blurs;
public static RenderEffect createBlurEffect(float x,float y,Shader.TileMode m){blurs++;return new RenderEffect();}}''')
put('android/graphics/RenderNode.java', '''package android.graphics;public class RenderNode {
public static java.util.ArrayList<RenderNode> all=new java.util.ArrayList<>();public int records;public boolean discarded,recording;public float alpha;
public Canvas canvas;public RenderNode(String s){all.add(this);}public void setRenderEffect(RenderEffect e){}
public void setPosition(int l,int t,int r,int b){}public Canvas beginRecording(int w,int h){if(recording)throw new AssertionError();recording=true;records++;return canvas=new Canvas();}
public void endRecording(){if(!recording)throw new AssertionError();recording=false;}public void setAlpha(float a){alpha=a;}
public void discardDisplayList(){discarded=true;}}''')
put('androidx/core/graphics/ColorUtils.java', '''package androidx.core.graphics;public class ColorUtils {
public static int blendARGB(int a,int b,float t){int c=0;for(int s=0;s<=24;s+=8)c|=Math.round(((a>>>s)&255)*(1-t)+((b>>>s)&255)*t)<<s;return c;}
public static int setAlphaComponent(int c,int a){return (c&0xffffff)|(a<<24);}}''')
put('org/telegram/messenger/AndroidUtilities.java', 'package org.telegram.messenger;public class AndroidUtilities {public static float dpf2(float a){return a;}}')
put('org/telegram/messenger/SharedConfig.java', 'package org.telegram.messenger;public class SharedConfig {public static boolean blur=true;public static boolean chatBlurEnabled(){return blur;}}')
put('org/telegram/messenger/LiteMode.java', 'package org.telegram.messenger;public class LiteMode {public static int FLAG_LIQUID_GLASS=1;public static boolean enabled=true;public static boolean isEnabled(int a){return enabled;}}')
put('org/telegram/ui/jerkgram/JgAppearance.java', 'package org.telegram.ui.jerkgram;public class JgAppearance {public static int panelAlpha(){return 77;}}')
put('org/telegram/ui/Components/blur3/source/BlurredBackgroundSource.java', '''package org.telegram.ui.Components.blur3.source;
public interface BlurredBackgroundSource {void draw(android.graphics.Canvas c,float l,float t,float r,float b);}''')
put('org/telegram/ui/Components/blur3/LiquidGlassEffect.java', '''package org.telegram.ui.Components.blur3;
public class LiquidGlassEffect {public static java.util.ArrayList<LiquidGlassEffect> all=new java.util.ArrayList<>();public int color;
public LiquidGlassEffect(android.graphics.RenderNode n){all.add(this);}public void update(float l,float t,float r,float b,float a,float c,float d,float e,float f,float g,float h,int tint){color=tint;}}''')
put('Test.java', '''import android.graphics.*;import android.os.Build;import org.telegram.ui.jerkgram.*;import org.telegram.messenger.*;
import org.telegram.ui.Components.blur3.*;import org.telegram.ui.Components.blur3.source.*;
public class Test {
static void check(boolean b){if(!b)throw new AssertionError();}
static class Wallpaper implements BlurredBackgroundSource {int draws;boolean fail;public void draw(Canvas c,float l,float t,float r,float b){draws++;check(c.x==-l&&c.y==-t);if(fail)throw new IllegalStateException();}}
static boolean draw(JgMessageGlassRenderer r,Canvas c,Wallpaper w,boolean ghost){return r.draw(c,new Path(),new Rect(10,20,200,100),new Paint(1),false,ghost,false,false,0xfff0f0ff,w,123,16);}
public static void main(String[] a){Wallpaper first=new Wallpaper(),second=new Wallpaper();JgMessageGlassRenderer one=new JgMessageGlassRenderer(),two=new JgMessageGlassRenderer();Canvas c=new Canvas();
check(draw(one,c,first,false)&&draw(two,c,second,true));check(RenderNode.all.size()==4&&RenderEffect.blurs==2&&LiquidGlassEffect.all.size()==2);
check(c.nodes.get(0)!=c.nodes.get(1)&&first.draws==1&&second.draws==1&&c.clips==2&&c.saves==0);
int normal=LiquidGlassEffect.all.get(0).color,ghost=LiquidGlassEffect.all.get(1).color;check((normal&0xffffff)>(ghost&0xffffff));check(normal==0xb0f9f9ff); // Day tint is the unchanged baseline.
for(int n=0;n<50;n++)check(draw(one,c,first,false));check(RenderNode.all.size()==4&&RenderEffect.blurs==2);
check(one.draw(c,new Path(),new Rect(10,20,200,100),new Paint(1),true,false,false,false,0xff604080,first,123,16));
int incomingNight=LiquidGlassEffect.all.get(0).color;check((incomingNight>>>24)==176&&(incomingNight&0xffffff)==0x353a46);
check(one.draw(c,new Path(),new Rect(10,20,200,100),new Paint(1),true,false,false,true,0xff604080,first,123,16));
check((LiquidGlassEffect.all.get(0).color&0xffffff)==0x353a46);
check(one.draw(c,new Path(),new Rect(10,20,200,100),new Paint(1),true,true,false,false,0xff604080,first,123,16));
check((LiquidGlassEffect.all.get(0).color>>>24)==224&&(LiquidGlassEffect.all.get(0).color&0xffffff)==0x20232a); // Retained night messages use a denser neutral layer.
 // Same material recipe for both directions, using the actual theme color.
one.release();check(RenderNode.all.get(0).discarded&&RenderNode.all.get(1).discarded&&!RenderNode.all.get(2).discarded);
Canvas software=new Canvas();software.hardware=false;check(!draw(one,software,first,false)&&RenderNode.all.size()==4);
Build.VERSION.SDK_INT=30;check(!draw(one,c,first,false));Build.VERSION.SDK_INT=31;check(draw(one,c,first,false)&&LiquidGlassEffect.all.size()==2);
SharedConfig.blur=false;check(!draw(one,c,first,false));SharedConfig.blur=true;first.fail=true;
try{draw(one,c,first,false);throw new AssertionError();}catch(IllegalStateException expected){}for(RenderNode n:RenderNode.all)check(!n.recording);
one.release();two.release();System.out.println("PASS: production per-cell GPU ownership, raw wallpaper coordinates, blur/refraction route, cache reuse, darker ghosts, API/lite/software fallback, balanced recordings and release");}}
''')
subprocess.run(['javac','-d',str(work/'classes')]+[str(p) for p in work.rglob('*.java')],check=True)
subprocess.run(['java','-cp',str(work/'classes'),'Test'],check=True)
