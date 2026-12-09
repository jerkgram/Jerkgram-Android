"""Execute production spring numerics. Shader/touch checks below are source guards, not GPU tests."""
from pathlib import Path
import subprocess, tempfile, re
root = Path(__file__).resolve().parents[2]
src = root / 'TMessagesProj/src/main/java/org/telegram/ui/Components/blur3'
with tempfile.TemporaryDirectory() as tmp:
    d = Path(tmp)
    test = d / 'MotionTest.java'
    test.write_text('''import org.telegram.ui.Components.blur3.LiquidSpring;
public class MotionTest {
 static int assertions;
 static void check(boolean b){assertions++;if(!b)throw new AssertionError();}
 static LiquidSpring run(int hz) {
  LiquidSpring s=new LiquidSpring();s.target=1;
  for(int i=0;i<hz;i++)s.step(1f/hz);
  check(Math.abs(s.value-1)<.002f);return s;
 }
 public static void main(String[] args){
  LiquidSpring a=run(60),b=run(120);
  check(Math.abs(a.value-b.value)<.002f);
  a.target=b.target=0;
  for(int i=0;i<240;i++){a.step(1f/60);b.step(1f/120);check(Float.isFinite(a.value)&&Math.abs(a.value)<1.2f);}
  check(!a.active()&&!b.active());check(a.value==0&&b.value==0);
  a.target=1; a.step(Float.NaN);a.step(-1);check(a.value==0);
  a.step(30);check(Float.isFinite(a.value)&&Math.abs(a.value)<2);
  for(int i=0;i<10000;i++) {a.target=(i%97)/48f-1;a.step(i%2==0?1f/60:1f/120);check(Float.isFinite(a.value)&&Math.abs(a.value)<1.5f);}
  a.reset();check(a.value==0&&a.velocity==0&&a.target==0&&!a.active());
  // Speed/direction enters through continuous spring velocity, not a restarted keyframe.
  a.target=1;a.step(.05f);float v=a.velocity;check(v>0);
  a.target=-1;a.step(.001f);check(a.velocity>0);
  for(int i=0;i<60;i++)a.step(1f/60);check(a.value<-.99f);
  System.out.println("PASS "+assertions+" spring assertions: 60/120 Hz, release, interruption, finite/bounded state, reset");
 }
}''')
    subprocess.run(['javac','-d',tmp,str(src/'LiquidSpring.java'),str(test)],check=True)
    subprocess.run(['java','-cp',tmp,'MotionTest'],check=True)
shader=(root/'TMessagesProj/src/main/res/raw/liquid_glass_shader.txt')
if not shader.exists(): shader=next((root/'TMessagesProj/src/main/res/raw').glob('liquid_glass_shader.*'))
s=shader.read_text()
assert all(name in s for name in ['touch_point','motion','pressure','refract(','img.eval','specular'])
renderer=(src/'drawable/BlurredBackgroundDrawable.java').read_text()
assert 'postInvalidateOnAnimation' in renderer and 'areAnimatorsEnabled' in renderer
assert 'ACTION_CANCEL' in renderer and 'isAttachedToWindow' in renderer
interaction = renderer[renderer.index('private void updateInteraction()'):renderer.index('private LiquidGlassEffect getJgLiquidEffect()')]
assert 'Bitmap' not in interaction and 'postDelayed' not in interaction
assert 'enabled == (liquidGlassEffect != null)' in renderer
assert 'liquidGlassEffect = new LiquidGlassEffect(renderNodeFill)' in renderer
for p in ['ActionBar/ActionBarPopupWindow.java','ActionBar/BottomSheet.java','ActionBar/AlertDialog.java','ActionBar/ActionBar.java','MainTabsActivity.java']:
    text=(root/'TMessagesProj/src/main/java/org/telegram/ui'/p).read_text()
    assert 'LiquidTouch.dispatch' in text and 'super.dispatchTouchEvent' in text, p
print('PASS source guards: shader data flow, dispatch forwarding, API/lifecycle hooks; GPU compilation NOT tested')

# Structural regression checks, not device/GPU evidence: every account popup must
# use the same live content capture, and dragging must retain the glass selector.
ui = root / 'TMessagesProj/src/main/java/org/telegram/ui'
tabs = (ui / 'MainTabsActivity.java').read_text()
assert 'JgPopupBackdrop.bind(o, visibleTab)' in tabs
assert 'visibleTab instanceof DialogsActivity' not in tabs
capture = (ui / 'jerkgram/JgPopupBackdrop.java').read_text()
assert 'content.draw(canvas)' in capture and 'source.setBlur(' in capture
assert 'removeOnPreDrawListener(capture)' in capture and 'watcher.shutdown()' in capture
assert 'Bitmap' not in capture.replace('Bitmap copies', '') and 'postDelayed' not in capture
layout = (ui / 'MainTabsLayout.java').read_text()
assert 'if (drawCustomSelector && !glass)' in layout
assert 'LiquidTouch.transitionProgress(jgLens, phase)' in layout
print('PASS account popup source/lifecycle and glass drag source guards (runtime not tested)')
