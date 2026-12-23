"""Compile the complete production protected-content policy with deterministic owners."""
from pathlib import Path
import re,subprocess,tempfile
root=Path(__file__).resolve().parents[2]
j=root/'TMessagesProj/src/main/java/org/telegram'
with tempfile.TemporaryDirectory() as tmp:
 d=Path(tmp)
 def put(pkg,name,body):
  p=d/pkg.replace('.','/')/(name+'.java');p.parent.mkdir(parents=True,exist_ok=True);p.write_text('package '+pkg+';\n'+body)
 def m(name,body):put('org.telegram.messenger',name,body)
 source=(j/'messenger/JgProtectedContent.java').read_text()
 keys=sorted(set(re.findall(r'Keys\.(\w+)',source)))
 m('JgSettingsStore','''public class JgSettingsStore {
 public static class Keys {'''+''.join(f'public static final String {k}="{k}";' for k in keys)+'''}
 static JgSettingsStore[] stores={new JgSettingsStore(),new JgSettingsStore()};
 java.util.Map<String,Object> values=new java.util.HashMap<>();public static JgSettingsStore account(int a){return stores[a];}
 public boolean getBoolean(String k,boolean v){return (Boolean)values.getOrDefault(k,v);}public int getInt(String k,int v){return (Integer)values.getOrDefault(k,v);}
 public void setInt(String k,int v){values.put(k,v);}public void setBoolean(String k,boolean v){values.put(k,v);}}
''')
 m('UserConfig','public class UserConfig {public long id=10;static UserConfig[] users={new UserConfig(),new UserConfig()};public static UserConfig getInstance(int a){return users[a];}public long getClientUserId(){return id;}}')
 m('JgStoryArchive','public class JgStoryArchive {public static final String ACCESS="archive";}')
 m('JgLocalSpeech','public class JgLocalSpeech {public static final String ACCESS="speech";public static boolean available(MessageObject o){return false;}}')
 m('NotificationCenter','public class NotificationCenter {public static int jgProtectedChatChanged=1;public static NotificationCenter getGlobalInstance(){return new NotificationCenter();}public void postNotificationName(int id,Object...args){}}')
 m('MessagesController','public class MessagesController {public static MessagesController getInstance(int a){return new MessagesController();}public boolean isPeerNoForwards(long d){return d==-7;}}')
 put('org.telegram.tgnet','TLRPC','public class TLRPC {public static class TL_messageActionHistoryClear{}public static class Message {public Object action;public boolean noforwards;public long dialog_id;public int ttl,ttl_period;public Media media=new Media();}public static class TL_message_secret extends Message{}public static class Media {public int ttl_seconds;public Object photo,document;}}')
 put('org.telegram.tgnet.tl','TL_stories','public class TL_stories {public static class StoryItem {public Object media;}}')
 m('DialogObject','public class DialogObject {public static boolean isEncryptedDialog(long id){return (id & 0x4000000000000000L)!=0 && id>0;}}')
 m('MessageObject','public class MessageObject {public int currentAccount;public long did=-7;public boolean jgRetainedView,jgDeleted;public org.telegram.tgnet.TLRPC.Message messageOwner=new org.telegram.tgnet.TLRPC.Message();public long getDialogId(){return did;}public static long getDialogId(org.telegram.tgnet.TLRPC.Message m){return m.dialog_id;}public static boolean isSecretMedia(org.telegram.tgnet.TLRPC.Message m){return m!=null&&m.ttl>0;}}')
 m('JgProtectedContent',source.split('\n',1)[1])
 m('Check','''public class Check {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[]args){
 MessageObject o=new MessageObject();o.messageOwner.noforwards=true;
 String[] actions={JgSettingsStore.Keys.PROTECTED_COPY,JgSettingsStore.Keys.PROTECTED_SAVE,JgSettingsStore.Keys.PROTECTED_SHARE,JgSettingsStore.Keys.PROTECTED_FORWARD,JgSettingsStore.Keys.PROTECTED_CAPTURE};
 for(String key:actions)ok(!JgProtectedContent.enabled(o,key));
 JgProtectedContent.setChatAllowed(0,-7,true);
 for(String key:actions)ok(JgProtectedContent.enabled(o,key));
 ok(JgProtectedContent.localForward(o));ok(o.messageOwner.noforwards);
 ok(!JgProtectedContent.retain(0)&&!JgProtectedContent.reopen(0));
 o.did=-8;for(String key:actions)ok(!JgProtectedContent.enabled(o,key));
 o.did=-7;o.currentAccount=1;ok(!JgProtectedContent.enabled(o,actions[0]));o.currentAccount=0;
 UserConfig.getInstance(0).id=99;ok(!JgProtectedContent.enabled(o,actions[0]));UserConfig.getInstance(0).id=10;
 ok(JgProtectedContent.enabled(o,actions[0]));
 JgSettingsStore.account(0).setBoolean(JgSettingsStore.Keys.PROTECTED_BYPASS,true);
 JgProtectedContent.setChatAllowed(0,-7,false);for(String key:actions)ok(!JgProtectedContent.enabled(o,key));
 o.did=-8;ok(JgProtectedContent.enabled(o,actions[0])); // global remains intact
 o.did=-7;JgProtectedContent.setChatAllowed(0,-7,true);o.messageOwner=new org.telegram.tgnet.TLRPC.TL_message_secret();o.did=0x4000000000000001L;o.messageOwner.dialog_id=o.did;ok(JgProtectedContent.localForward(o));JgProtectedContent.setChatAllowed(0,o.did,false);ok(!JgProtectedContent.localForward(o));
 ok(JgProtectedContent.canArchive(o.messageOwner));
 JgSettingsStore.account(0).setBoolean(JgSettingsStore.Keys.RETAIN_EPHEMERAL,false);
 o.messageOwner.ttl=5;ok(!JgProtectedContent.canArchive(o.messageOwner));
 for(String key:actions)ok(!JgProtectedContent.canAcquire(o,key));
 o.messageOwner.ttl=0;o.messageOwner.ttl_period=60;ok(JgProtectedContent.canArchive(o.messageOwner));
 ok(o.messageOwner.ttl_period==60); // archive policy must not rewrite native expiry metadata
 var ordinary=new org.telegram.tgnet.TLRPC.Message();ordinary.dialog_id=7;ordinary.ttl_period=86400;
 ok(JgProtectedContent.canArchive(ordinary));ok(ordinary.ttl_period==86400);
 ordinary.action=new org.telegram.tgnet.TLRPC.TL_messageActionHistoryClear();ok(!JgProtectedContent.canArchive(ordinary));
 o.messageOwner.ttl_period=0;ok(JgProtectedContent.canArchive(o.messageOwner));
 JgSettingsStore.account(0).setBoolean(JgSettingsStore.Keys.RETAIN_EPHEMERAL,true);
 JgSettingsStore.account(0).setBoolean(JgSettingsStore.Keys.REOPEN_EPHEMERAL,true);
 ok(JgProtectedContent.retain(0)&&JgProtectedContent.reopen(0));
 JgProtectedContent.setChatAllowed(0,o.did,true);
 o.messageOwner.ttl=5;
 ok(JgProtectedContent.canAcquire(o,JgSettingsStore.Keys.PROTECTED_FORWARD));
 ok(JgProtectedContent.localForward(o));
 JgSettingsStore.account(0).setBoolean(JgSettingsStore.Keys.RETAIN_EPHEMERAL,false);
 ok(!JgProtectedContent.canAcquire(o,JgSettingsStore.Keys.PROTECTED_FORWARD));
 System.out.println("PASS production per-chat access: five actions, explicit deny, global fallback, account/login isolation, TTL archive excluded, explicit retention controls forwarding/reopen, raw flags unchanged, secret-chat access and explicit deny");
 }}''')
 subprocess.run(['javac','-d',str(d),*[str(p) for p in d.rglob('*.java')]],check=True)
 subprocess.run(['java','-cp',str(d),'org.telegram.messenger.Check'],check=True)
# Source checks distinguish an allowed UI button from actual downloader/forward permission.
resources=(j/'messenger/JgProtectedResources.java').read_text()
assert 'JgProtectedContent.canAcquire(object, setting)' in resources
assert 'JgProtectedContent.canAcquire(j.object, j.setting)' in resources
forward=(j/'messenger/JgProtectedForward.java').read_text()
assert 'allowedSources(account,messages)' in forward and 'allowedSources(account,sources)' in forward
cell=(j/'ui/Cells/ChatMessageCell.java').read_text()
assert 'jgRetainedOverlay.draw(canvas' in cell
assert cell.count('photoImage.draw(canvas)')==1
retained=(j/'messenger/JgRetainedMedia.java').read_text()
assert retained.index('int originalTtl=')<retained.index('message.ttl=0;')
assert 'local.jgRetainedTtl=originalTtl;' in retained
print('PASS source wiring: resource acquisition/recheck, batch forward recheck, image paths, original TTL retained for badge')

profile = (j / 'ui/ProfileActivity.java').read_text()
assert '() -> (currentEncryptedChat != null || isPeerNoForwards()) && !jgLocalContentAllowed' in profile
assert 'enabled(currentAccount, getDialogId(), operation)' in profile
viewer = (j / 'ui/PhotoViewer.java').read_text()
capture = viewer.split('long captureDialogId = messageObject', 1)[1].split('windowLayoutParams.softInputMode', 1)[0]
assert 'object.dialogId' in capture and 'messageObject.currentAccount' in capture
assert 'avatarsDialogId' not in capture
print('PASS source wiring: secret profile permission and current media owner')
