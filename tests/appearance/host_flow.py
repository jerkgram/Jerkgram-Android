"""Exercise production backdrop lifecycle and section renderer with controlled Android owners.
Proves local lifecycle/RenderNode ownership, not GPU appearance or device runtime.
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


with tempfile.TemporaryDirectory(prefix='jg-appearance-') as tmp:
    d = Path(tmp)

    def put(path, content):
        target = d / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content)

    def stub(package, name, body):
        put(package.replace('.', '/') + '/' + name + '.java', f'package {package}; {body}')

    put('org/telegram/ui/jerkgram/JgProfileBackdrop.java',
        (JAVA / 'ui/jerkgram/JgProfileBackdrop.java').read_text())
    # Compile the actual nested renderer, retaining its production code unchanged.
    glass = (JAVA / 'ui/jerkgram/JgGlass.java').read_text()
    put('org/telegram/ui/jerkgram/JgGlass.java', '''package org.telegram.ui.jerkgram;
import java.util.ArrayList; import android.view.View; import android.view.ViewParent; import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
class JgGlass {static me.vkryl.core.reference.ReferenceList<BlurredBackgroundDrawableViewFactory> factories=new me.vkryl.core.reference.ReferenceList<>();static Object panel(Theme.ResourcesProvider p){return null;}
''' + block(glass, '    public static void register(') + block(glass, '    public static BlurredBackgroundDrawableViewFactory factoryFor(') + block(glass, '    public static final class SectionRenderer') + '''
static SectionRenderer renderer(RecyclerListView v, BlurredBackgroundDrawableViewFactory f){return new SectionRenderer(v,f,null);}}
''')
    stub('org.telegram.ui.jerkgram', 'JgAppearance', 'public class JgAppearance {public static boolean enabled(){return true;}}')
    # Exercise the actual production ImageLoader animation-filter parser. The old
    # backdrop filter passed a name where this parser expects numeric dimensions.
    loader = (JAVA / 'messenger/ImageLoader.java').read_text()
    animation = loader[loader.index('} else if (cacheImage.imageType == FileLoader.IMAGE_TYPE_ANIMATION) {'):]
    parser = block(animation, '                if (cacheImage.filter != null) {')
    stub('org.telegram.messenger', 'NativeAnimationFilter', """public class NativeAnimationFilter {
static class CacheImage {String filter;}
public static void validate(String filter){
CacheImage cacheImage=new CacheImage();cacheImage.filter=filter;
boolean limitFps=false,precache=false,fistFrame=false,notCreateStream=false,pframe=false;
""" + parser + """
if(!isAnimatedAvatar(filter))throw new AssertionError("native avatar streaming path required");
}
""" + block(loader, '    private boolean isAnimatedAvatar(').replace('private boolean', 'private static boolean') + '}')
    stub('android.content', 'Context', 'public class Context {}')
    stub('android.os', 'Build', 'public class Build {public static class VERSION {public static int SDK_INT=36;}}')
    stub('android.text', 'TextUtils', 'public class TextUtils {public static boolean equals(CharSequence a,CharSequence b){return java.util.Objects.equals(a,b);}}')
    stub('android.graphics', 'Color', 'public class Color {public static final int WHITE=0xffffffff;}')
    stub('android.graphics', 'Paint', 'public class Paint {public int color,alpha;public void setColor(int c){color=c;} public void setAlpha(int a){alpha=a;}}')
    stub('android.graphics', 'Rect', '''public class Rect {public int left,top,right,bottom;
public void set(Rect r){left=r.left;top=r.top;right=r.right;bottom=r.bottom;}}''')
    stub('android.graphics', 'RectF', '''public class RectF {public float left,top,right,bottom;
public RectF(float l,float t,float r,float b){left=l;top=t;right=r;bottom=b;}}''')
    stub('android.graphics', 'Canvas', '''public class Canvas {public void save(){} public void restore(){}
public void clipRect(float l,float t,float r,float b){} public void translate(float x,float y){}
public void scale(float a,float b,float c,float e){} public void drawColor(int c){}
public int saveLayerAlpha(float a,float b,float c,float e,int f){return 0;}
public void restoreToCount(int n){} public void drawRect(float a,float b,float c,float e,Paint p){}}''')
    stub('android.graphics.drawable', 'Drawable', '''public class Drawable {
public android.graphics.Rect getBounds(){return new android.graphics.Rect();}
public int getIntrinsicWidth(){return 100;} public int getIntrinsicHeight(){return 100;}
public void setBounds(int a,int b,int c,int d){} public void setBounds(android.graphics.Rect r){}
public void draw(android.graphics.Canvas c){}}''')
    stub('android.view', 'View', '''public class View {public static final int VISIBLE=0,IMPORTANT_FOR_ACCESSIBILITY_NO=2;
public int window=0,invalidations;public boolean shown=true;public ViewParent parent;private java.util.Map<Integer,Object> tags=new java.util.HashMap<>();
public Object getTag(int id){return tags.get(id);}public void setTag(int id,Object o){tags.put(id,o);}public ViewParent getParent(){return parent;}public View(android.content.Context c){}
public void setImportantForAccessibility(int n){} public void invalidate(){invalidations++;}
public int getWidth(){return 1000;}public int getHeight(){return 2000;}
public int getWindowVisibility(){return window;} public boolean isShown(){return shown;}
protected void onDraw(android.graphics.Canvas c){} protected void onAttachedToWindow(){}
protected void onDetachedFromWindow(){} protected void onWindowVisibilityChanged(int n){}
public void onVisibilityAggregated(boolean b){}}''')
    stub('android.view', 'ViewParent', 'public interface ViewParent {}')
    stub('android.view', 'ViewGroup', 'public class ViewGroup extends View implements ViewParent {public ViewGroup(){super(null);}}')
    stub('org.telegram.messenger', 'R', 'public class R {public static class id {public static int jg_glass_factory=1;}}')
    stub('android.animation', 'ValueAnimator', 'public class ValueAnimator {public static boolean enabled=true;public static boolean areAnimatorsEnabled(){return enabled;}}')
    stub('org.telegram.messenger', 'Utilities', 'public class Utilities {public interface Callback<T>{void run(T t);}}')
    stub('org.telegram.messenger', 'AndroidUtilities', 'public class AndroidUtilities {public static float dpf2(float n){return n;}}')
    stub('org.telegram.messenger', 'SharedConfig', '''public class SharedConfig {public static boolean animations=true;
public static boolean chatBlurEnabled(){return true;}public static boolean animationsEnabled(){return animations;}}''')
    stub('org.telegram.messenger', 'LiteMode', '''public class LiteMode {public static int FLAG_LIQUID_GLASS=1,FLAG_AUTOPLAY_VIDEOS=2;
public static boolean saver; public static java.util.Set<Utilities.Callback<Boolean>> listeners=new java.util.HashSet<>();
public static boolean isEnabled(int n){return true;}public static boolean isPowerSaverApplied(){return saver;}
public static void addOnPowerSaverAppliedListener(Utilities.Callback<Boolean> l){listeners.add(l);}
public static void removeOnPowerSaverAppliedListener(Utilities.Callback<Boolean> l){listeners.remove(l);}}''')
    stub('org.telegram.messenger', 'JgLocalPremium', 'public class JgLocalPremium {public static int backdropTint(int account){return 0;}}')
    stub('org.telegram.messenger', 'JgSettingsStore', '''public class JgSettingsStore {
public static class Keys {public static final String ANIMATED_BACKGROUND="Jg_AnimatedBackground";}
private static JgSettingsStore[] stores={new JgSettingsStore(),new JgSettingsStore()};
private java.util.Map<String,Boolean> values=new java.util.HashMap<>();
public static JgSettingsStore account(int a){return stores[a];}
public boolean getBoolean(String k,boolean def){return values.getOrDefault(k,def);}
public void setBoolean(String k,boolean v){values.put(k,v);}}''')
    stub('org.telegram.messenger', 'UserConfig', '''public class UserConfig {
public static UserConfig getInstance(int a){return new UserConfig();}
public org.telegram.tgnet.TLObject getCurrentUser(){return null;}}''')
    stub('org.telegram.messenger', 'NotificationCenter', '''public class NotificationCenter {public static final int jgAppearanceChanged=99;
public static int didSetNewTheme=1,didSetNewWallpapper=2,userInfoDidLoad=3,chatInfoDidLoad=4,observers;
private static NotificationCenter instance=new NotificationCenter();
public interface NotificationCenterDelegate {void didReceivedNotification(int id,int account,Object...args);}
public static NotificationCenter getGlobalInstance(){return instance;}public static NotificationCenter getInstance(int a){return instance;}
public void addObserver(Object o,int n){observers++;}public void removeObserver(Object o,int n){observers--;}}''')
    stub('org.telegram.messenger', 'ImageLocation', """public class ImageLocation {public static int TYPE_BIG=1;
public String key;public ImageLocation(String k){key=k;}
public static ImageLocation getForUserOrChat(int a,Object p,int t){
long id=p instanceof org.telegram.tgnet.TLRPC.User?((org.telegram.tgnet.TLRPC.User)p).photo.photo_id:
p instanceof org.telegram.tgnet.TLRPC.Chat?((org.telegram.tgnet.TLRPC.Chat)p).photo.photo_id:0;
return new ImageLocation(a+":photo:"+id);}
public static ImageLocation getForPhoto(Object s,org.telegram.tgnet.TLRPC.Photo p){return new ImageLocation("video:"+p.id);}
public String getKey(Object a,Object b,boolean c){return key;}}""")
    stub('org.telegram.messenger', 'ImageReceiver', """public class ImageReceiver {
private android.view.View parent;public ImageReceiver(Object v){parent=(android.view.View)v;}
public interface Delegate {void run(Object r,boolean s,boolean t,boolean c);}
public boolean allow,running;public ImageLocation media;public String filter,prefix;public int bindings;
public byte crossfade;public boolean oldImage;public int duration,draws;
public void setAspectFit(boolean b){}public void setCrossfadeAlpha(byte b){crossfade=b;}
public void setCrossfadeWithOldImage(boolean b){oldImage=b;}public void setCrossfadeDuration(int n){duration=n;}public void setDelegate(Delegate d){}
public void setCurrentAccount(int a){}public void setImage(Object...args){bindings++;media=(ImageLocation)args[0];filter=(String)args[1];if(media!=null)NativeAnimationFilter.validate(filter);running=allow&&media!=null;invalidate();}
public void setUniqKeyPrefix(String p){prefix=p;}public void setAllowStartAnimation(boolean b){allow=b;}public void setAllowStartLottieAnimation(boolean b){}
public void setAutoRepeat(int n){}public void setAutoRepeatCount(int n){}public void setUseSharedAnimationQueue(boolean b){}
public void startAnimation(){running=allow&&media!=null;}public void stopAnimation(){running=false;}
public void invalidate(){parent.invalidate();}public void frame(){if(running)invalidate();}
public boolean hasNotThumb(){return false;} // A retained crossfade cover is not included by this native predicate.
public void setImageCoords(int a,int b,int c,int d){}public void draw(android.graphics.Canvas c){draws++;}
public void onAttachedToWindow(){}public void onDetachedFromWindow(){}}""")
    stub('org.telegram.tgnet', 'TLRPC', """public class TLRPC {
public static class PeerPhoto {public boolean has_video,personal;public long photo_id;}
public static class User extends TLObject {public long id;public PeerPhoto photo=new PeerPhoto();}
public static class Chat extends TLObject {public long id;public PeerPhoto photo=new PeerPhoto();}
public static class VideoSize {}
public static class Photo {public long id;public java.util.ArrayList<VideoSize> video_sizes=new java.util.ArrayList<>();}
public static class UserFull {public Photo personal_photo,profile_photo,fallback_photo;}
public static class ChatFull {public long id;public Photo chat_photo;}}""")
    stub('org.telegram.messenger', 'FileLoader', """public class FileLoader {
public static org.telegram.tgnet.TLRPC.VideoSize getClosestVideoSizeWithSize(java.util.ArrayList<org.telegram.tgnet.TLRPC.VideoSize> s,int n){if(n!=1000)throw new AssertionError("actual avatar video required");return s.isEmpty()?null:s.get(0);}}""")
    stub('org.telegram.messenger', 'MessagesController', """public class MessagesController {
private static MessagesController[] instances={new MessagesController(),new MessagesController()};
public static MessagesController getInstance(int a){return instances[a];}public int userLoads,chatLoads;
public static class DialogPhotos {public java.util.ArrayList<org.telegram.tgnet.TLRPC.Photo> photos=new java.util.ArrayList<>();}
private java.util.Map<Long,DialogPhotos> galleries=new java.util.HashMap<>();
public DialogPhotos getDialogPhotos(long id){return galleries.computeIfAbsent(id,k->new DialogPhotos());}
public java.util.Map<Long,org.telegram.tgnet.TLRPC.UserFull> users=new java.util.HashMap<>();
public java.util.Map<Long,org.telegram.tgnet.TLRPC.ChatFull> chats=new java.util.HashMap<>();
public org.telegram.tgnet.TLRPC.UserFull getUserFull(long id){return users.get(id);}
public org.telegram.tgnet.TLRPC.ChatFull getChatFull(long id){return chats.get(id);}
public void loadFullUser(Object u,int guid,boolean force){userLoads++;}
public void loadFullChat(long id,int guid,boolean force){chatLoads++;}}""")
    stub('org.telegram.tgnet', 'TLObject', 'public class TLObject {}')
    stub('org.telegram.ui.ActionBar', 'BaseFragment', 'public class BaseFragment {private static int next;private final int guid=++next;public boolean paused;public boolean isPaused(){return paused;}public int getClassGuid(){return guid;}}')
    stub('org.telegram.ui.ActionBar', 'Theme', '''public class Theme {public static boolean dark=true;public static int key_windowBackgroundGray;
public interface ResourcesProvider {boolean isDark();}
public static android.graphics.drawable.Drawable getCachedWallpaperNonBlocking(){return null;}
public static int getColor(int k,ResourcesProvider r){return 0;}public static boolean isCurrentThemeDark(){return dark;}}''')
    stub('me.vkryl.core.reference', 'ReferenceList', 'public class ReferenceList<T> extends java.util.ArrayList<T>{}')
    stub('org.telegram.ui.Components.chat', 'ViewPositionWatcher', 'public class ViewPositionWatcher {}')
    stub('org.telegram.ui.Components', 'RecyclerListView', '''public class RecyclerListView extends android.view.View {
public RecyclerListView(){super(null);}public interface SectionBackground {void beginDraw();
void run(android.graphics.Canvas c,android.graphics.RectF r,Float top,Float bottom,Float alpha);}}''')
    source_package = 'org.telegram.ui.Components.blur3.source'
    stub(source_package, 'BlurredBackgroundSource', '''public interface BlurredBackgroundSource {
org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable createDrawable();
void draw(android.graphics.Canvas c,float l,float t,float r,float b);}''')
    stub(source_package, 'BlurredBackgroundSourceRenderNode', '''public class BlurredBackgroundSourceRenderNode implements BlurredBackgroundSource {
public int recordings,blurChanges;public BlurredBackgroundSourceRenderNode(BlurredBackgroundSource f){}
public void setBlur(float r){blurChanges++;}public android.graphics.Canvas beginRecording(int w,int h){recordings++;return new android.graphics.Canvas();}
public void endRecording(){}public void invalidateDisplayListForDrawables(){}
public void draw(android.graphics.Canvas c,float l,float t,float r,float b){}
public org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable createDrawable(){return new org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable();}}''')
    draw_package = 'org.telegram.ui.Components.blur3.drawable'
    stub(draw_package, 'BlurredBackgroundDrawable', '''public class BlurredBackgroundDrawable {
public int l,t,r,b,alpha,changes;public float top,bottom;
public BlurredBackgroundDrawable setPadding(int n){return this;}
public void setRadius(float a,float b,float c,float d){top=a;bottom=c;changes++;}
public void setBounds(int a,int b,int c,int d){l=a;t=b;r=c;this.b=d;}
public void setAlpha(int n){alpha=n;changes++;}public void draw(android.graphics.Canvas c){}public void updateColors(){}}''')
    stub(draw_package, 'BlurredBackgroundDrawableSource', '''public class BlurredBackgroundDrawableSource extends BlurredBackgroundDrawable {
public BlurredBackgroundDrawableSource(org.telegram.ui.Components.blur3.source.BlurredBackgroundSource s){}}''')
    stub('org.telegram.ui.Components.blur3', 'BlurredBackgroundDrawableViewFactory', '''public class BlurredBackgroundDrawableViewFactory {public void enableAppearanceTracking(){}
public java.util.ArrayList<org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable> created=new java.util.ArrayList<>();
public org.telegram.ui.Components.blur3.source.BlurredBackgroundSource source;
public BlurredBackgroundDrawableViewFactory(org.telegram.ui.Components.chat.ViewPositionWatcher w,android.view.ViewGroup v,org.telegram.ui.Components.blur3.source.BlurredBackgroundSource s){source=s;}
public void setLiquidGlassEffectAllowed(boolean b){}public void setLinkedViewsRef(Object o){}public void setLinkedDrawablesRef(Object o){}
public org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable create(Object v,Object p){
var d=new org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable();created.add(d);return d;}}''')
    put('org/telegram/ui/jerkgram/Test.java', """package org.telegram.ui.jerkgram;
import android.animation.ValueAnimator;import android.graphics.*;import org.telegram.messenger.*;import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;import org.telegram.ui.Components.*;
import org.telegram.ui.Components.blur3.*;import org.telegram.ui.Components.blur3.source.*;
public class Test {
static void check(boolean b){if(!b)throw new AssertionError();}
static Object field(Object o,String key)throws Exception {var f=o.getClass().getDeclaredField(key);f.setAccessible(true);return f.get(o);}
static void call(Object o,String key)throws Exception {var m=o.getClass().getDeclaredMethod(key);m.setAccessible(true);m.invoke(o);}
static JgProfileBackdrop backdrop(int account,BaseFragment owner,org.telegram.tgnet.TLObject peer)throws Exception {
var b=new JgProfileBackdrop(null,null);b.setOwner(owner);b.setPeer(account,peer);call(b,"onAttachedToWindow");return b;}
static ImageReceiver receiver(JgProfileBackdrop b)throws Exception{return (ImageReceiver)field(b,"avatar");}
static void draw(JgProfileBackdrop b){b.onDraw(new Canvas());}
static TLRPC.User user(long id,boolean video){var u=new TLRPC.User();u.id=id;u.photo.photo_id=id;u.photo.has_video=video;return u;}
static TLRPC.Photo photo(long id){var p=new TLRPC.Photo();p.id=id;p.video_sizes.add(new TLRPC.VideoSize());return p;}
static TLRPC.UserFull full(long id){var f=new TLRPC.UserFull();f.profile_photo=photo(id);return f;}
public static void main(String[] ignored)throws Exception {
var controller=MessagesController.getInstance(0);var aOwner=new BaseFragment();var user=user(11,true);
var a=backdrop(0,aOwner,user);draw(a);var image=receiver(a);
check(image.crossfade==1&&image.oldImage&&image.duration==280&&image.draws>0); // Keep drawing the retained cover during cold loading.
check(controller.userLoads==1&&image.media==null); // No video until authorized full Photo arrives.
var source=(BlurredBackgroundSourceRenderNode)field(a,"node");int records=source.recordings;
for(int n=0;n<100;n++)draw(a);check(source.recordings==records&&controller.userLoads==1);
controller.users.put(11L,full(11));a.didReceivedNotification(NotificationCenter.userInfoDidLoad,0,11L);
draw(a);check(image.running&&image.media.key.equals("video:11"));check("avatar".equals(image.filter));
records=source.recordings;
for(int n=0;n<100;n++){image.frame();draw(a);draw(a);}
check(source.recordings==records+100&&source.blurChanges==1); // New frames share the cached blur effect.
var normal=backdrop(0,new BaseFragment(),user(12,false));draw(normal);
check(receiver(normal).media==null&&!receiver(normal).running&&controller.userLoads==1);
var bController=MessagesController.getInstance(1);bController.users.put(11L,full(11));
var b=backdrop(1,new BaseFragment(),user);draw(b);check(receiver(b).running);
check(image.prefix!=null&&!image.prefix.equals(receiver(b).prefix)); // Separate native decoder cache identity per fragment.
var sameAccount=backdrop(0,new BaseFragment(),user);draw(sameAccount);
check(receiver(sameAccount).running&&!image.prefix.equals(receiver(sameAccount).prefix));
call(sameAccount,"onDetachedFromWindow");check(image.running);
JgSettingsStore.account(0).setBoolean(JgSettingsStore.Keys.ANIMATED_BACKGROUND,false);
JgProfileBackdrop.refreshAnimationSettings(0);check(!image.running&&image.media==null&&image.prefix==null);check(receiver(b).running);
int bindings=image.bindings;for(int n=0;n<100;n++)draw(a);check(image.bindings==bindings);
JgSettingsStore.account(0).setBoolean(JgSettingsStore.Keys.ANIMATED_BACKGROUND,true);
JgProfileBackdrop.refreshAnimationSettings(0);check(image.running&&image.media.key.equals("video:11"));
aOwner.paused=true;image.frame();check(!image.running&&!image.allow);
aOwner.paused=false;draw(a);check(image.running);
a.onVisibilityAggregated(false);check(!image.running);a.onVisibilityAggregated(true);check(image.running);
a.window=8;a.onWindowVisibilityChanged(8);check(!image.running);
a.window=0;a.onWindowVisibilityChanged(0);check(image.running);
LiteMode.saver=true;for(var l:LiteMode.listeners)l.run(true);check(!image.running&&!receiver(b).running);
LiteMode.saver=false;for(var l:LiteMode.listeners)l.run(false);check(image.running);
ValueAnimator.enabled=false;SharedConfig.animations=false;image.frame();check(image.running);
ValueAnimator.enabled=true;SharedConfig.animations=true;
user.photo.has_video=false;a.setPeer(0,user);draw(a);check(image.running&&image.media!=null);
user.photo.has_video=true; // Full Photo video_sizes is authoritative even when peer flags are stale.
// Updated photo must never replay the previous resource or repeat full-info loads.
user.photo.photo_id=13;a.setPeer(0,user);draw(a);check(image.media==null&&controller.userLoads==2);
controller.users.put(11L,full(13));a.didReceivedNotification(NotificationCenter.userInfoDidLoad,0,11L);
draw(a);check(image.media.key.equals("video:13"));
user.photo.photo_id=14;user.photo.has_video=false;controller.getDialogPhotos(11).photos.add(photo(14));
a.setPeer(0,user);draw(a);check(image.running&&image.media.key.equals("video:14")); // Gallery can precede full info.
// Chat/channel avatar videos use ChatFull.chat_photo, not the user-only convenience helper.
var chat=new TLRPC.Chat();chat.id=22;chat.photo.photo_id=22;chat.photo.has_video=true;
var chatFull=new TLRPC.ChatFull();chatFull.id=22;chatFull.chat_photo=photo(22);bController.chats.put(22L,chatFull);
b.setPeer(1,chat);draw(b);check(receiver(b).media.key.equals("video:22"));
org.telegram.ui.ActionBar.Theme.dark=false;draw(a);
var tint=(android.graphics.Paint)field(a,"tint");check(tint.color==android.graphics.Color.WHITE&&tint.alpha==196);
org.telegram.ui.ActionBar.Theme.dark=true;draw(a);check(tint.alpha==88);
call(a,"onDetachedFromWindow");call(b,"onDetachedFromWindow");call(normal,"onDetachedFromWindow");
check(LiteMode.listeners.isEmpty()&&NotificationCenter.observers==0);check(!image.running&&!receiver(b).running);
android.os.Build.VERSION.SDK_INT=23;var old=backdrop(0,new BaseFragment(),user);draw(old);
check(field(old,"node")==null&&receiver(old).running);call(old,"onDetachedFromWindow");
var factory=new BlurredBackgroundDrawableViewFactory(null,null,null);
var parentRoot=new android.view.ViewGroup();var nested=new android.view.ViewGroup();var control=new android.view.View(null);
nested.parent=parentRoot;control.parent=nested;check(JgGlass.factoryFor(control)==null);
JgGlass.register(parentRoot,factory);check(JgGlass.factoryFor(control)==factory);
var innerFactory=new BlurredBackgroundDrawableViewFactory(null,null,null);JgGlass.register(nested,innerFactory);
check(JgGlass.factoryFor(control)==innerFactory); // The closest screen owns its controls, not an account-wide map.
var renderer=JgGlass.renderer(new RecyclerListView(),factory);var canvas=new Canvas();
for(int pass=0;pass<1000;pass++){
renderer.beginDraw();renderer.run(canvas,new RectF(12,0,400,300),16f,16f,1f);
renderer.run(canvas,new RectF(12,330,400,900),16f,16f,.5f);
renderer.run(canvas,new RectF(12,930,400,1080),16f,16f,1f);
check(factory.created.size()==3);check(factory.created.get(0).b==300);
check(factory.created.get(1).b==900&&factory.created.get(1).alpha==127);
check(factory.created.get(2).b==1080);
}
for(var card:factory.created)check(card.changes==2);
System.out.println("PASS appearance: native decoder filter parsing, avatar video binding, static covers, late full-info, frame invalidation, changed photo, chat avatars, account toggle, lifecycle cleanup, bounded section nodes");
}}
""")
    subprocess.run(['javac', '-d', str(d / 'classes')] + [str(p) for p in d.rglob('*.java')], check=True)
    subprocess.run(['java', '-cp', str(d / 'classes'), 'org.telegram.ui.jerkgram.Test'], check=True)
