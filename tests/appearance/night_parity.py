"""Compare production night tint/opacity across GPU and direct album fallback.
Uses host graphics shims: verifies material inputs, not GPU output pixels.
"""
from pathlib import Path
import runpy
import subprocess

root = Path(__file__).resolve().parents[2]
results = []
for suite in ['messages_flow', 'gpu_flow']:
    ns = runpy.run_path(str(root / 'tests/appearance' / (suite + '.py')))
    work, put = ns['work'], ns['put']
    put('org/telegram/ui/jerkgram/JgAppearance.java', '''package org.telegram.ui.jerkgram;
public class JgAppearance {public static int panel=77;public static int panelAlpha(){return panel;}}''')
    if suite == 'messages_flow':
        operation = '''JgGlassEffect effect=new JgGlassEffect();Paint p=new Paint(1);p.setColor(color);
effect.draw(new Canvas(0xff000000,70),new Path(),new Rect(10,20,200,100),p,true,ghost,selected,null);
java.lang.reflect.Field field=JgGlassEffect.class.getDeclaredField("fill");field.setAccessible(true);
Paint fill=(Paint)field.get(effect);int tint=(fill.getColor()&0xffffff)|(fill.getAlpha()<<24);'''
    else:
        operation = '''JgMessageGlassRenderer effect=new JgMessageGlassRenderer();
effect.draw(new Canvas(),new Path(),new Rect(10,20,200,100),new Paint(1),true,ghost,selected,false,color,(c,l,t,r,b)->{},123,16);
int tint=org.telegram.ui.Components.blur3.LiquidGlassEffect.all.get(org.telegram.ui.Components.blur3.LiquidGlassEffect.all.size()-1).color;effect.release();'''
    put('NightParity.java', '''import android.graphics.*;import org.telegram.ui.jerkgram.*;
public class NightParity {public static void main(String[] args)throws Exception {
for(int color:new int[]{0xff303948,0xff604080,0xff88aabb})
for(int panel:new int[]{26,77,255})for(boolean selected:new boolean[]{false,true})for(boolean ghost:new boolean[]{false,true}) {
JgAppearance.panel=panel;
''' + operation + '\nSystem.out.println(Integer.toHexString(tint));}}}')
    subprocess.run(['javac', '-d', str(work/'classes')] + [str(p) for p in work.rglob('*.java')], check=True)
    results.append(subprocess.check_output(['java', '-cp', str(work/'classes'), 'NightParity'], text=True).splitlines())
assert results[0] == results[1], 'Night material differs between GPU and direct album path'
print(f'PASS: {len(results[0])} night GPU/direct material comparisons, including selection, ghosts and panel opacity')
