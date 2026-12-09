"""Production appearance policy + fill restoration + navigation propagation.
Controlled Android owners; not a GPU/device visual test.
"""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / 'TMessagesProj/src/main/java/org/telegram'


def block(source, marker):
    start = source.index(marker)
    end = source.index('{', start) + 1
    depth = 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


with tempfile.TemporaryDirectory(prefix='jg-settings-') as tmp:
    d = Path(tmp)

    def put(path, text):
        target = d / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text)

    def stub(package, name, body):
        put(package.replace('.', '/') + '/' + name + '.java', f'package {package}; {body}')

    put('org/telegram/ui/jerkgram/JgAppearance.java', (JAVA / 'ui/jerkgram/JgAppearance.java').read_text())
    stub('org.telegram.messenger', 'JgSettingsStore', '''public class JgSettingsStore {
public static class Keys {public static String GLASS_INTERFACE="glass",GLASS_TRANSPARENCY="level";}
static JgSettingsStore instance=new JgSettingsStore();public static int reads,writes;
java.util.Map<String,Object> map=new java.util.HashMap<>();public static JgSettingsStore global(){return instance;}
public boolean getBoolean(String k,boolean def){reads++;return (boolean)map.getOrDefault(k,def);}
public int getInt(String k,int def){reads++;return (int)map.getOrDefault(k,def);}
public void setBoolean(String k,boolean v){writes++;map.put(k,v);}
public void setInt(String k,int v){writes++;map.put(k,v);}}''')
    stub('org.telegram.messenger', 'NotificationCenter', '''public class NotificationCenter {
public static int jgAppearanceChanged=1,events;static NotificationCenter global=new NotificationCenter();
public static NotificationCenter getGlobalInstance(){return global;}public void postNotificationName(int id){events++;}}''')
    stub('org.telegram.ui.jerkgram', 'JgGlass', 'class JgGlass {static void refreshColors(){}}')
    stub('android.os', 'Build', 'public class Build {public static class VERSION {public static int SDK_INT=36;}}')
    stub('android.graphics', 'Color', 'public class Color {public static final int TRANSPARENT=0;}')
    stub('android.graphics.drawable', 'Drawable', 'public class Drawable {}')
    stub('android.graphics.drawable', 'ColorDrawable', '''public class ColorDrawable extends Drawable {
int color;public ColorDrawable(int color){this.color=color;}public int getColor(){return color;}public void setColor(int c){color=c;}}''')
    stub('android.view', 'View', '''public class View {android.graphics.drawable.Drawable background;
java.util.Map<Integer,Object> tags=new java.util.HashMap<>();
public Object getTag(int id){return tags.get(id);}public void setTag(int id,Object o){tags.put(id,o);}
public android.graphics.drawable.Drawable getBackground(){return background;}
public void setBackground(android.graphics.drawable.Drawable d){background=d;}}''')
    stub('org.telegram.messenger', 'R', 'public class R {public static class id {public static int jg_original_background=1;}}')
    stub('org.telegram.ui.ActionBar', 'Theme', '''public class Theme {public static int key_listSelector=4,key_windowBackgroundWhite=1,key_dialogBackground=3,key_windowBackgroundGray=2,white=123,gray=456;
public interface ResourcesProvider {}public static int getColor(int key,ResourcesProvider p){return key==1?white:gray;}}''')
    stub('android.content.res', 'ColorStateList', 'public class ColorStateList {public int color;public ColorStateList(int c){color=c;}public static ColorStateList valueOf(int c){return new ColorStateList(c);}public boolean isStateful(){return false;}public int getDefaultColor(){return color;}}')
    stub('android.graphics.drawable', 'GradientDrawable', 'public class GradientDrawable extends Drawable {public android.content.res.ColorStateList getColor(){return new android.content.res.ColorStateList(org.telegram.ui.ActionBar.Theme.white);}}')
    stub('android', 'R', 'public class R {public static class id {public static int mask=9;}}')
    stub('android.graphics.drawable', 'RippleDrawable', """public class RippleDrawable extends Drawable {
public Drawable content,mask;android.content.res.ColorStateList color;
public RippleDrawable(android.content.res.ColorStateList c,Drawable d,Drawable m){color=c;content=d;mask=m;}
public int getNumberOfLayers(){return content==null?1:2;} public int getId(int i){return content==null||i==1?9:0;}
public Drawable getDrawable(int i){return content==null||i==1?mask:content;}
public android.content.res.ColorStateList getColor(){return color;}}""")
    stub('org.telegram.ui.Cells', 'BaseCell', """public class BaseCell {
public static class RippleDrawableSafe extends android.graphics.drawable.RippleDrawable {
public RippleDrawableSafe(android.content.res.ColorStateList c,android.graphics.drawable.Drawable d,android.graphics.drawable.Drawable m){super(c,d,m);}}}""")
    for cell in ['GraySectionCell', 'ShadowSectionCell', 'TextInfoPrivacyCell']:
        stub('org.telegram.ui.Cells', cell, f'public class {cell} extends android.view.View {{}}')
    stub('org.telegram.ui.jerkgram', 'JgSettingsFragment', 'public class JgSettingsFragment extends org.telegram.ui.ActionBar.BaseFragment {}')
    surface = (JAVA / 'ui/jerkgram/JgSettingsSurface.java').read_text()
    roots = ['SettingsActivity', 'PrivacySettingsActivity', 'LanguageSelectActivity', 'NotificationsSettingsActivity',
             'DataSettingsActivity', 'ProfileActivity', 'ThemeActivity', 'FiltersSetupActivity', 'SessionsActivity', 'LiteModeSettingsActivity']
    stub('org.telegram.ui.Stars', 'StarsIntroActivity', 'public class StarsIntroActivity extends org.telegram.ui.ActionBar.BaseFragment {}')
    stub('org.telegram.ui.TON', 'TONIntroActivity', 'public class TONIntroActivity extends org.telegram.ui.ActionBar.BaseFragment {}')
    for name in roots + ['ChatActivity', 'LoginActivity']:
        stub('org.telegram.ui', name, f'public class {name} extends org.telegram.ui.ActionBar.BaseFragment {{}}')
    put('org/telegram/ui/jerkgram/JgSettingsSurface.java', '''package org.telegram.ui.jerkgram;
import android.view.View;import android.graphics.Color;import android.graphics.drawable.Drawable;import android.graphics.drawable.ColorDrawable;
import org.telegram.ui.ActionBar.BaseFragment;import org.telegram.ui.ActionBar.Theme;import org.telegram.ui.Cells.*;
public class JgSettingsSurface {
''' + block(surface, '    public static boolean isSettingsRoot(')
        + block(surface, '    private static final class SavedFill')
        + block(surface, '    public static void clearFill(') + 'public static void refreshPanels(){} }')
    base = (JAVA / 'ui/ActionBar/BaseFragment.java').read_text()
    put('org/telegram/ui/ActionBar/BaseFragment.java', '''package org.telegram.ui.ActionBar;
public class BaseFragment {private boolean jgSettingsSurface;
''' + block(base, '    public boolean usesJgSettingsSurface(')
        + block(base, '    public void enableJgSettingsSurface(')
        + block(base, '    private void inheritJgSettingsSurface(')
        + 'public void navigate(BaseFragment child){inheritJgSettingsSurface(child);}}')
    # Both normal/debug create paths and all native presentation variants carry material.
    assert base.count('return performCreateViewImpl(context);') == 2
    creation = block(base, '    private View performCreateViewImpl(')
    assert creation.index('finishJgCreateView(createView(context))') < creation.index('onViewCreated(view)')
    assert 'return view;' in creation
    assert base.count('inheritJgSettingsSurface(fragment);') == 4
    assert 'inheritJgSettingsSurface(params.fragment)' in base
    assert 'fragmentView = performCreateView(parentLayout.getView().getContext());' in base
    settings = (JAVA / 'ui/SettingsActivity.java').read_text()
    assert 'jgBackdrop.setOwner(this)' in settings
    assert 'fragment.enableJgSettingsSurface()' in block(settings, '    private void presentSettingFragment(')
    put('org/telegram/ui/jerkgram/SettingsHarness.java', '''package org.telegram.ui.jerkgram;
import android.view.View;import android.graphics.drawable.*;import org.telegram.ui.ActionBar.*;
import org.telegram.messenger.*;
public class SettingsHarness {
static void check(boolean value){if(!value)throw new AssertionError();}
public static void main(String[] args){
check(JgAppearance.enabled()&&JgAppearance.transparency()==70&&JgAppearance.panelAlpha()==77);
int reads=JgSettingsStore.reads;for(int i=0;i<10000;i++){JgAppearance.enabled();JgAppearance.panelAlpha();}
check(JgSettingsStore.reads==reads); // render policy never rereads preferences
View selector=new View();android.content.res.ColorStateList feedback=new android.content.res.ColorStateList(42);
RippleDrawable opaque=new RippleDrawable(feedback,new ColorDrawable(Theme.white),new ColorDrawable(-1));
selector.setBackground(opaque);JgSettingsSurface.clearFill(selector,null);
RippleDrawable clear=(RippleDrawable)selector.getBackground();check(clear!=opaque&&clear.content==null&&clear.getColor().getDefaultColor()==Theme.getColor(Theme.key_listSelector,null));
JgSettingsSurface.clearFill(selector,null);check(selector.getBackground()==clear);
JgAppearance.setEnabled(false);JgSettingsSurface.clearFill(selector,null);check(selector.getBackground()==opaque);
JgAppearance.setEnabled(true);
RippleDrawable customRipple=new RippleDrawable(feedback,new ColorDrawable(999),new ColorDrawable(-1));
selector.setBackground(customRipple);JgSettingsSurface.clearFill(selector,null);check(selector.getBackground()==customRipple);
View row=new View();ColorDrawable white=new ColorDrawable(Theme.white);row.setBackground(white);
JgSettingsSurface.clearFill(row,null);check(((ColorDrawable)row.getBackground()).getColor()==0&&row.getBackground()!=white);
Drawable transparent=row.getBackground();JgSettingsSurface.clearFill(row,null);check(row.getBackground()==transparent);
JgAppearance.setEnabled(false);check(JgAppearance.panelAlpha()==255);
Theme.white=789;JgSettingsSurface.clearFill(row,null);check(row.getBackground()==white&&white.getColor()==789);
JgAppearance.setEnabled(true);JgSettingsSurface.clearFill(row,null);
ColorDrawable custom=new ColorDrawable(999);row.setBackground(custom);JgSettingsSurface.clearFill(row,null);
JgAppearance.setEnabled(false);JgSettingsSurface.clearFill(row,null);check(row.getBackground()==custom);
View shadow=new org.telegram.ui.Cells.ShadowSectionCell();Drawable original=new Drawable();shadow.setBackground(original);
JgAppearance.setEnabled(true);
android.view.View rounded=new android.view.View();android.graphics.drawable.Drawable shape=new android.graphics.drawable.GradientDrawable();rounded.setBackground(shape);
JgSettingsSurface.clearFill(rounded,null);check(rounded.getBackground()!=shape);
JgAppearance.setEnabled(false);JgSettingsSurface.clearFill(rounded,null);check(rounded.getBackground()==shape);
JgAppearance.setEnabled(true);JgSettingsSurface.clearFill(shadow,null);check(shadow.getBackground()!=original);
JgAppearance.setEnabled(false);JgSettingsSurface.clearFill(shadow,null);check(shadow.getBackground()==original);
JgAppearance.setTransparency(999);check(JgAppearance.transparency()==90);
JgAppearance.setEnabled(true);check(JgAppearance.panelAlpha()==26);
JgAppearance.setTransparency(-20);check(JgAppearance.transparency()==0&&JgAppearance.panelAlpha()==255);
int writes=JgSettingsStore.writes;JgAppearance.setTransparency(0);check(JgSettingsStore.writes==writes);
check(JgSettingsStore.global().getBoolean(JgSettingsStore.Keys.GLASS_INTERFACE,false));
check(JgSettingsStore.global().getInt(JgSettingsStore.Keys.GLASS_TRANSPARENCY,-1)==0);
BaseFragment root=new org.telegram.ui.SettingsActivity(),child=new BaseFragment(),grandchild=new BaseFragment();
root.navigate(child);child.navigate(grandchild);check(child.usesJgSettingsSurface()&&grandchild.usesJgSettingsSurface());
BaseFragment chat=new org.telegram.ui.ChatActivity(),login=new org.telegram.ui.LoginActivity();root.navigate(chat);root.navigate(login);
check(!chat.usesJgSettingsSurface()&&!login.usesJgSettingsSurface());
check(!new BaseFragment().usesJgSettingsSurface());
BaseFragment editor=new BaseFragment();new org.telegram.ui.ProfileActivity().navigate(editor);check(editor.usesJgSettingsSurface());
BaseFragment jgChild=new BaseFragment();new JgSettingsFragment().navigate(jgChild);check(jgChild.usesJgSettingsSurface());
System.out.println("PASS settings: cached global policy, runtime ON/OFF, intensity clamp/persistence, reversible themed fills, recycled row safety, nested navigation and exclusions");
}}
''')
    subprocess.run(['javac', '-d', str(d / 'classes')] + [str(p) for p in d.rglob('*.java')], check=True)
    subprocess.run(['java', '-cp', str(d / 'classes'), 'org.telegram.ui.jerkgram.SettingsHarness'], check=True)
