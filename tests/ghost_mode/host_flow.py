"""Compile production Ghost policy/store against controlled Android/TL/storage owners.
No Telegram server/device is simulated; assertions prove local policy and scheduling only.
"""
from pathlib import Path
import re
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
java = root / 'TMessagesProj/src/main/java/org/telegram'
with tempfile.TemporaryDirectory(prefix='jg-ghost-') as tmp:
    d = Path(tmp)
    def put(path, text):
        p = d / path
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text)
    for name in ('JgGhostMode', 'JgSettingsStore', 'SendMessageChatArguments'):
        put(f'org/telegram/messenger/{name}.java', (java / f'messenger/{name}.java').read_text())
    put('android/content/SharedPreferences.java', '''package android.content; import java.util.*;
public interface SharedPreferences { Map<String,?> getAll(); Editor edit(); interface Editor {
Editor putBoolean(String k,boolean v); Editor putInt(String k,int v); Editor putLong(String k,long v);
Editor putString(String k,String v); Editor remove(String k); void apply(); }}''')
    put('android/content/Context.java', '''package android.content; import java.util.*;
public class Context { public static int MODE_PRIVATE=0; public int reads;
Map<String,Prefs> files=new HashMap<>(); public SharedPreferences getSharedPreferences(String n,int mode){reads++;return files.computeIfAbsent(n,k->new Prefs());}
public Info getApplicationInfo(){return new Info();} public static class Info {public String dataDir="/tmp";}
static class Prefs implements SharedPreferences {Map<String,Object> m=new HashMap<>(); public Map<String,?> getAll(){return new HashMap<>(m);}
public Editor edit(){return new Edit();} class Edit implements Editor {Map<String,Object> pending=new HashMap<>();
public Editor putBoolean(String k,boolean v){pending.put(k,v);return this;} public Editor putInt(String k,int v){pending.put(k,v);return this;}
public Editor putLong(String k,long v){pending.put(k,v);return this;} public Editor putString(String k,String v){pending.put(k,v);return this;}
public Editor remove(String k){pending.put(k,null);return this;} public void apply(){pending.forEach((k,v)->{if(v==null)m.remove(k);else m.put(k,v);});}}}}
''')
    put('org/telegram/tgnet/TLObject.java', 'package org.telegram.tgnet; public class TLObject {}')
    policy = (java/'messenger/JgGhostMode.java').read_text()
    tl_src = (java/'tgnet/TLRPC.java').read_text()
    # Validate all referenced TL classes against the current source, not invented TL names.
    actions = re.findall(r'public static class (\w+) extends SendMessageAction', tl_src)
    requests = set(re.findall(r'TLRPC\.(TL_\w+)',policy)) - set(actions)
    for cls in requests:
        assert re.search(r'class '+cls+r'\b',tl_src), cls
    put('org/telegram/tgnet/TLRPC.java', '''package org.telegram.tgnet; import java.util.*; public class TLRPC {
public static class User {public boolean bot;}
public static class InputMedia extends TLObject {}
public static class SendMessageAction extends TLObject {}
''' + '\n'.join(f'public static class {name} extends SendMessageAction {{}}' for name in actions) + '\n' + '\n'.join(
        f'public static class {name} extends TLObject {{public int schedule_date,flags;public boolean typing;public SendMessageAction action;}}' for name in sorted(requests)) + '''
public static class TL_error extends TLObject {public int code;public String text;}
public static class Message {public int date; public HashMap<String,String> params; public String message="unchanged"; public long random_id=77;}
}''')
    put('org/telegram/tgnet/tl/TL_account.java','package org.telegram.tgnet.tl; import org.telegram.tgnet.*; public class TL_account {public static class updateStatus extends TLObject {public boolean offline;}}')
    put('org/telegram/messenger/JgStoryPrivacy.java','package org.telegram.messenger; public class JgStoryPrivacy {public static boolean suppress(int a, org.telegram.tgnet.TLObject r){return false;}}')
    put('org/telegram/tgnet/tl/TL_stories.java','package org.telegram.tgnet.tl; import org.telegram.tgnet.*; public class TL_stories {public static class TL_stories_readStories extends TLObject {} public static class TL_stories_incrementStoryViews extends TLObject {}}')
    put('org/telegram/tgnet/ConnectionsManager.java','''package org.telegram.tgnet; public class ConnectionsManager {public static int now=1000;
public static ConnectionsManager getInstance(int a){return new ConnectionsManager();} public int getCurrentTime(){return now;}}''')
    put('org/telegram/messenger/UserConfig.java','package org.telegram.messenger; public class UserConfig {public static final int MAX_ACCOUNT_COUNT=4; public static int selectedAccount; public static final UserConfig[] accounts={new UserConfig(),new UserConfig(),new UserConfig(),new UserConfig()};public org.telegram.tgnet.TLRPC.User user=new org.telegram.tgnet.TLRPC.User();public static UserConfig getInstance(int a){return accounts[a];}public org.telegram.tgnet.TLRPC.User getCurrentUser(){return user;}}')
    put('org/telegram/messenger/ApplicationLoader.java','package org.telegram.messenger; public class ApplicationLoader {public static boolean isScreenOn=true,mainInterfacePausedStageQueue; public static long mainInterfacePausedStageQueueTime=System.currentTimeMillis()-2000; public static android.content.Context applicationContext=new android.content.Context();}')
    put('org/telegram/messenger/JgDeletedMediaDownload.java','package org.telegram.messenger; public class JgDeletedMediaDownload {public static void stop(int a){}}')
    put('org/telegram/messenger/JgMediaReplyLink.java','package org.telegram.messenger; public class JgMediaReplyLink {static final String PARENT="jg_media_reply_parent_v1";}')
    put('org/telegram/messenger/DialogObject.java','package org.telegram.messenger; public class DialogObject {public static boolean isEncryptedDialog(long id){return id==Long.MIN_VALUE;}}')
    put('org/telegram/messenger/MessageObject.java','''package org.telegram.messenger; import org.telegram.tgnet.*;
public class MessageObject {public boolean scheduled;public TLRPC.Message messageOwner=new TLRPC.Message(); public boolean isEphemeral(){return false;} public long getDialogId(){return 42;}}''')
    put('org/telegram/messenger/SendMessagesHelper.java','''package org.telegram.messenger; import java.util.*;
public class SendMessagesHelper {public static class SendMessageParams {
public int scheduleDate,ttl,quick_reply_shortcut_id; public long peer=42,ephemeralReceiverBotId;
public Object retryMessageObject,poll,pollSendParams,sendingStory;public MessageObject replyToMsg;
public String quick_reply_shortcut;public SendMessageChatArguments sendMessageChatArguments;
public HashMap<String,String> params;}}
''')
    put('org/telegram/messenger/MessagesStorage.java','''package org.telegram.messenger; import java.util.*; import org.telegram.tgnet.*;
public class MessagesStorage {public static int writes;public static MessagesStorage getInstance(int a){return new MessagesStorage();}
public void putMessages(ArrayList<TLRPC.Message> rows,boolean a,boolean b,boolean c,int d,int mode,long thread){if(mode!=1)throw new AssertionError();writes++;}}''')
    put('org/telegram/messenger/NotificationCenter.java','''package org.telegram.messenger; public class NotificationCenter {public static int replaceMessagesObjects=1;
public static NotificationCenter getInstance(int a){return new NotificationCenter();}public void postNotificationName(int id,Object... args){}}''')
    def block(text, marker):
        a = text.index(marker)
        end = text.index('{', a) + 1
        depth = 1
        while depth:
            depth += (text[end] == '{') - (text[end] == '}')
            end += 1
        return text[a:end]
    sh = (java/'messenger/SendMessagesHelper.java').read_text()
    helpers = block(sh,'    private void jgPrepareGhostSend(') + block(sh,'    private void jgGhostUploaded(')
    put('org/telegram/messenger/HostSend.java', '\n'.join([
        'package org.telegram.messenger; import java.util.*; import org.telegram.tgnet.*; import org.telegram.messenger.SendMessagesHelper.SendMessageParams;',
        'class HostSend {int currentAccount; HashMap<String,ArrayList<DelayedMessage>> delayedMessages=new HashMap<>();',
        'static class DelayedMessage {int type; MessageObject obj; ArrayList<MessageObject> messageObjects; HashMap<Object,Object> extraHashMap=new HashMap<>();}',
        helpers,
        'void prepare(SendMessageParams p){jgPrepareGhostSend(p);} void uploaded(DelayedMessage d,TLRPC.InputMedia m,long b){jgGhostUploaded(d,m,b);} }'
    ]))
    cm = (java/'tgnet/ConnectionsManager.java').read_text()
    start = cm.index('    private void sendRequestInternal(')
    guard = cm[cm.index('{', start)+1:cm.index('        if (BuildVars.LOGS_ENABLED)',start)]
    put('org/telegram/messenger/HostNetwork.java', '\n'.join([
        'package org.telegram.messenger; import org.telegram.tgnet.*;',
        'class HostNetwork {int currentAccount,serializations; interface Complete {void run(TLObject o,TLRPC.TL_error e);} interface Timestamp {void run(TLObject o,TLRPC.TL_error e,int t);}',
        'void send(TLObject object,Complete onComplete,Timestamp onCompleteTimestamp){'+guard+'serializations++;}}'
    ]))
    mc_source = (java/'messenger/MessagesController.java').read_text()
    presence_start = mc_source.index('            boolean hideOnline = ')
    presence = mc_source[presence_start:mc_source.index('            if (updatesQueueChannels.size()',presence_start)]
    put('org/telegram/messenger/HostPresence.java', '\n'.join([
        'package org.telegram.messenger; import java.util.*; import org.telegram.tgnet.*; import org.telegram.tgnet.tl.*;',
        'class HostPresence {int currentAccount,statusRequest,statusSettingState;boolean offlineSent,jgHideOnline,ignoreSetOnline;long lastStatusUpdateTime;',
        'Fake connection=new Fake();Fake getConnectionsManager(){return connection;} void tick(){'+presence+'}',
        'interface Done {void run(TLObject o,TLRPC.TL_error e);} static class Fake {ArrayList<Boolean> sent=new ArrayList<>();ArrayList<Done> callbacks=new ArrayList<>();long pauseTime;int cancelled;long getPauseTime(){return pauseTime;}void cancelRequest(int id,boolean b){cancelled++;}int sendRequest(TL_account.updateStatus r,Done cb){sent.add(r.offline);callbacks.add(cb);return sent.size();} void complete(){for(var cb:new ArrayList<>(callbacks))cb.run(null,null);callbacks.clear();}}}'
    ]))
    put('org/telegram/messenger/Test.java','''package org.telegram.messenger;
import java.util.*;import org.telegram.tgnet.*;import org.telegram.tgnet.tl.*;
public class Test {
static void check(boolean b){if(!b)throw new AssertionError();}
static void setting(int a,String key,boolean b){JgSettingsStore.account(a).setBoolean(key,b);}
static MessageObject row(SendMessagesHelper.SendMessageParams p){MessageObject o=new MessageObject();o.messageOwner.params=p.params;o.messageOwner.date=p.scheduleDate;o.scheduled=p.scheduleDate!=0;return o;}
static SendMessagesHelper.SendMessageParams send(){return new SendMessagesHelper.SendMessageParams();}
public static void main(String[] ignored)throws Exception {
JgSettingsStore.warmUp();
for(String k:JgGhostMode.SETTING_KEYS){check(!JgSettingsStore.ghostEnabled(0,k)); setting(0,k,true);check(!JgSettingsStore.ghostEnabled(1,k));}
int reads=ApplicationLoader.applicationContext.reads;
for(int n=0;n<10000;n++)check(JgGhostMode.readGhost(0));
check(ApplicationLoader.applicationContext.reads==reads);
TLObject[] read={new TLRPC.TL_messages_readEncryptedHistory(),new TLRPC.TL_messages_readHistory(),new TLRPC.TL_channels_readHistory(),new TLRPC.TL_messages_readDiscussion(),new TLRPC.TL_messages_readSavedHistory(),new TLRPC.TL_messages_readMessageContents(),new TLRPC.TL_channels_readMessageContents(),new TLRPC.TL_messages_readMentions()};
for(TLObject r:read){check(JgGhostMode.suppressRequest(0,r));check(!JgGhostMode.suppressRequest(1,r));}
check(!JgGhostMode.suppressRequest(0,new TLObject()));
TLRPC.SendMessageAction[] present={new TLRPC.TL_sendMessageTypingAction(),new TLRPC.TL_sendMessageRecordAudioAction(),new TLRPC.TL_sendMessageRecordVideoAction(),new TLRPC.TL_sendMessageRecordRoundAction(),new TLRPC.TL_sendMessageUploadPhotoAction(),new TLRPC.TL_sendMessageUploadVideoAction(),new TLRPC.TL_sendMessageUploadAudioAction(),new TLRPC.TL_sendMessageUploadDocumentAction(),new TLRPC.TL_sendMessageUploadRoundAction(),new TLRPC.TL_sendMessageChooseStickerAction(),new TLRPC.TL_sendMessageGamePlayAction(),new TLRPC.TL_sendMessageEmojiInteraction(),new TLRPC.TL_sendMessageEmojiInteractionSeen()};
for(var a:present){var r=new TLRPC.TL_messages_setTyping();r.action=a;check(JgGhostMode.suppressRequest(0,r));check(!JgGhostMode.suppressRequest(1,r));}
TLRPC.SendMessageAction[] allowed={new TLRPC.TL_sendMessageCancelAction(),new TLRPC.TL_sendMessageStopDraftAction(),new TLRPC.TL_sendMessageTextDraftAction(),new TLRPC.TL_sendMessageRichMessageDraftAction(),new TLRPC.TL_sendMessageGeoLocationAction(),new TLRPC.TL_sendMessageChooseContactAction(),new TLRPC.TL_sendMessageHistoryImportAction(),new TLRPC.TL_speakingInGroupCallAction()};
for(var a:allowed)check(!JgGhostMode.suppressAction(0,a));
setting(0,JgSettingsStore.Keys.HIDE_TYPING,false);check(!JgGhostMode.suppressAction(0,present[0]));check(JgGhostMode.suppressAction(0,present[1]));
var encrypted=new TLRPC.TL_messages_setEncryptedTyping();encrypted.typing=true;setting(0,JgSettingsStore.Keys.HIDE_TYPING,true);check(JgGhostMode.suppressRequest(0,encrypted));encrypted.typing=false;check(!JgGhostMode.suppressRequest(0,encrypted));
var status=new TL_account.updateStatus();JgGhostMode.applyPresence(0,status);check(status.offline);status.offline=false;JgGhostMode.applyPresence(1,status);check(!status.offline);setting(0,JgSettingsStore.Keys.HIDE_ONLINE,false);JgGhostMode.applyPresence(0,status);check(!status.offline);
long m=1024L*1024;long[] sizes={-1,0,2*m,2*m+1,10*m,10*m+1,50*m,50*m+1,200*m-1,200*m,200*m+1,350*m,Long.MAX_VALUE};int[] delays={11,11,11,12,12,15,15,20,20,30,30,30,30};for(int i=0;i<sizes.length;i++)check(JgGhostMode.delaySeconds(sizes[i])==delays[i]);
var p=send();JgGhostMode.prepareSend(0,p);check(p.scheduleDate==1011);var o=row(p);check(JgGhostMode.isAutomatic(o));JgGhostMode.uploaded(o,20*m);var req=new TLRPC.TL_messages_sendMedia();JgGhostMode.finalizeSend(0,req,List.of(o));check(req.schedule_date==1015&&o.messageOwner.date==1015);check(o.messageOwner.random_id==77&&o.messageOwner.message.equals("unchanged"));int writes=MessagesStorage.writes;
ConnectionsManager.now=1200;JgGhostMode.finalizeSend(0,req,List.of(o));check(req.schedule_date==1015&&MessagesStorage.writes==writes);
// A restart reconstructs pending native rows/params, with no private timer/Activity references.
var restart=new MessageObject();restart.messageOwner.date=o.messageOwner.date;restart.messageOwner.params=new HashMap<>(o.messageOwner.params);var retried=new TLRPC.TL_messages_sendMedia();JgGhostMode.finalizeSend(0,retried,List.of(restart));check(retried.schedule_date==1015);
var a=send();var b=send();JgGhostMode.prepareSend(0,a);JgGhostMode.prepareSend(0,b);var ao=row(a);var bo=row(b);JgGhostMode.uploaded(ao,5*m);JgGhostMode.uploaded(bo,6*m);var album=new TLRPC.TL_messages_sendMultiMedia();JgGhostMode.finalizeSend(0,album,List.of(ao,bo));check(album.schedule_date==1215&&ao.messageOwner.date==bo.messageOwner.date);
var unknown=send();JgGhostMode.prepareSend(0,unknown);var text=new TLRPC.TL_messages_sendMessage();JgGhostMode.finalizeSend(0,text,List.of(row(unknown)));check(text.schedule_date==1211);
var explicit=send();explicit.scheduleDate=9000;JgGhostMode.prepareSend(0,explicit);var explicitRequest=new TLRPC.TL_messages_sendMedia();explicitRequest.schedule_date=9000;JgGhostMode.finalizeSend(0,explicitRequest,List.of(row(explicit)));check(explicitRequest.schedule_date==9000&&explicit.params==null);check(!JgGhostMode.isAutomatic(row(explicit)));
var ttl=send();ttl.ttl=Integer.MAX_VALUE;JgGhostMode.prepareSend(0,ttl);check(ttl.ttl==Integer.MAX_VALUE&&ttl.scheduleDate==0);
var secret=send();secret.peer=Long.MIN_VALUE;JgGhostMode.prepareSend(0,secret);check(secret.scheduleDate==0);
var off=send();JgGhostMode.prepareSend(1,off);check(off.scheduleDate==0);
var dependent=send();dependent.params=new HashMap<>();dependent.params.put(JgMediaReplyLink.PARENT,"123");JgGhostMode.prepareSend(0,dependent);check(dependent.scheduleDate==0);
setting(0,JgSettingsStore.Keys.DELETED_MESSAGES_V2,true);
UserConfig.getInstance(0).user.bot=true;
for(String key:JgGhostMode.SETTING_KEYS)check(!JgSettingsStore.ghostEnabled(0,key));
for(var r:read)check(!JgGhostMode.suppressRequest(0,r));
var botPresence=new TL_account.updateStatus();JgGhostMode.applyPresence(0,botPresence);check(!botPresence.offline);
check(JgSettingsStore.deletedMessagesEnabled(0));
var botSend=send();JgGhostMode.prepareSend(0,botSend);check(botSend.scheduleDate==0&&botSend.params==null);
check(JgGhostMode.forwardDate(0,42,0)==0);check(JgGhostMode.forwardDate(0,42,9000)==9000);
UserConfig.getInstance(0).user.bot=false;
check(JgGhostMode.forwardDate(0,42,0)==1211);check(JgGhostMode.forwardDate(0,42,9000)==9000);check(JgGhostMode.forwardDate(1,42,0)==0);check(JgGhostMode.forwardDate(0,Long.MIN_VALUE,0)==0);
setting(0,JgSettingsStore.Keys.READ_GHOST,false);for(var r:read)check(!JgGhostMode.suppressRequest(0,r));
setting(0,JgSettingsStore.Keys.PROFILE_INFO,true);setting(0,JgSettingsStore.Keys.DELETED_MESSAGES_V2,true);JgSettingsStore.account(0).clearGhostSettings();for(String k:JgGhostMode.SETTING_KEYS)check(!JgSettingsStore.ghostEnabled(0,k));check(JgSettingsStore.deletedMessagesEnabled(0));check(JgSettingsStore.account(0).getBoolean(JgSettingsStore.Keys.PROFILE_INFO,false));
// Reload production store from controlled persisted SharedPreferences to check per-account values.
setting(0,JgSettingsStore.Keys.HIDE_TYPING,true);var field=JgSettingsStore.class.getDeclaredField("accountInstances");field.setAccessible(true);field.set(null,new JgSettingsStore[4]);check(JgSettingsStore.ghostEnabled(0,JgSettingsStore.Keys.HIDE_TYPING));check(!JgSettingsStore.ghostEnabled(1,JgSettingsStore.Keys.HIDE_TYPING));
// Real central guard: suppression invokes error cleanup, never serialization or fake success.
var network=new HostNetwork();setting(0,JgSettingsStore.Keys.READ_GHOST,true);int[] callbacks={0};
network.send(new TLRPC.TL_messages_readHistory(),(r,e)->{check(r==null&&e!=null&&e.code==-2000);callbacks[0]++;},null);check(network.serializations==0&&callbacks[0]==1);
network.send(new TLRPC.TL_messages_readHistory(),null,(r,e,t)->{check(r==null&&e!=null);callbacks[0]++;});check(network.serializations==0&&callbacks[0]==2);
network.currentAccount=1;network.send(new TLRPC.TL_messages_readHistory(),null,null);check(network.serializations==1);
// Production album preparation and upload-to-member identity mapping, including live toggle.
setting(0,JgSettingsStore.Keys.DELAYED_SEND,true);var sender=new HostSend();
var ga=send();ga.params=new HashMap<>();ga.params.put("groupId","7");sender.prepare(ga);var gar=row(ga);
var group=new HostSend.DelayedMessage();group.type=4;group.messageObjects=new ArrayList<>(List.of(gar));sender.delayedMessages.put("group_7",new ArrayList<>(List.of(group)));
setting(0,JgSettingsStore.Keys.DELAYED_SEND,false);var gb=send();gb.params=new HashMap<>();gb.params.put("groupId","7");sender.prepare(gb);check(gb.scheduleDate==ga.scheduleDate&&gb.params.containsKey(JgGhostMode.AUTO));
var gbr=row(gb);group.messageObjects.add(gbr);var am=new TLRPC.InputMedia();var bm=new TLRPC.InputMedia();group.extraHashMap.put(gar,"a");group.extraHashMap.put("a",am);group.extraHashMap.put(gbr,"b");group.extraHashMap.put("b",bm);sender.uploaded(group,am,5*m);sender.uploaded(group,bm,6*m);var groupRequest=new TLRPC.TL_messages_sendMultiMedia();JgGhostMode.finalizeSend(0,groupRequest,group.messageObjects);check(groupRequest.schedule_date==1215&&gar.messageOwner.date==gbr.messageOwner.date);
var nativeFirst=send();nativeFirst.params=new HashMap<>();nativeFirst.params.put("groupId","8");sender.prepare(nativeFirst);check(nativeFirst.scheduleDate==0);var nativeGroup=new HostSend.DelayedMessage();nativeGroup.messageObjects=new ArrayList<>(List.of(row(nativeFirst)));sender.delayedMessages.put("group_8",new ArrayList<>(List.of(nativeGroup)));setting(0,JgSettingsStore.Keys.DELAYED_SEND,true);var nativeSecond=send();nativeSecond.params=new HashMap<>();nativeSecond.params.put("groupId","8");sender.prepare(nativeSecond);check(nativeSecond.scheduleDate==0&&!nativeSecond.params.containsKey(JgGhostMode.AUTO));
// Real stock presence branch: ON sends offline once; OFF resumes foreground online without restart.
setting(0,JgSettingsStore.Keys.HIDE_ONLINE,true);var presence=new HostPresence();presence.tick();check(presence.connection.sent.equals(List.of(true)));presence.connection.complete();presence.tick();check(presence.connection.sent.size()==1);
setting(0,JgSettingsStore.Keys.HIDE_ONLINE,false);presence.tick();check(presence.connection.sent.equals(List.of(true,false)));presence.connection.complete();
ApplicationLoader.mainInterfacePausedStageQueue=true;presence.tick();check(presence.connection.sent.equals(List.of(true,false,true)));presence.connection.complete();ApplicationLoader.mainInterfacePausedStageQueue=false;presence.tick();check(presence.connection.sent.equals(List.of(true,false,true,false)));presence.connection.complete();
// New account bootstrap defaults OFF, preserves explicit values, and runs only once.
JgSettingsStore.account(2).setBoolean(JgSettingsStore.Keys.HIDE_TYPING,true);
JgSettingsStore.account(2).seedGhostForNewAccount();
for(String k:JgGhostMode.SETTING_KEYS)check(JgSettingsStore.ghostEnabled(2,k)==k.equals(JgSettingsStore.Keys.HIDE_TYPING));
setting(2,JgSettingsStore.Keys.READ_GHOST,false);JgSettingsStore.account(2).seedGhostForNewAccount();check(!JgGhostMode.readGhost(2));
JgSettingsStore.global().setBoolean(JgSettingsStore.Keys.PRELOGIN_GHOST,false);JgSettingsStore.account(3).seedGhostForNewAccount();for(String k:JgGhostMode.SETTING_KEYS)check(!JgSettingsStore.ghostEnabled(3,k));
JgSettingsStore.global().setBoolean(JgSettingsStore.Keys.PRELOGIN_GHOST,true);JgSettingsStore.account(3).seedGhostForNewAccount();check(!JgGhostMode.readGhost(3));
System.out.println("PASS Ghost policy/store: account isolation, persistence, toggles, read/activity/presence matrix, exact MiB boundaries, native dates, album sum, retry/restart, explicit schedule, TTL/secret/linked guards");
}}
''')
    subprocess.run(['javac','-d',str(d/'classes'),*[str(p) for p in d.rglob('*.java')]],check=True)
    subprocess.run(['java','-cp',str(d/'classes'),'org.telegram.messenger.Test'],check=True)

# Integration contracts in production owners; these are source evidence, not runtime coverage.
mc=(java/'messenger/MessagesController.java').read_text()
local=mc[mc.index('    public void markDialogAsRead(long'):mc.index('    public void fetchCommunityPendingJoinRequests')]
assert local.index('processPendingRead(')<local.index('if (createReadTask &&')
assert local.index('processDialogsUpdateRead(')<local.index('if (createReadTask &&')
contents=mc[mc.index('    public void markMessageContentAsRead('):mc.index('    public void markMentionMessageAsRead(')]
assert contents.index('markMessagesContentAsRead(')<contents.index('if (JgGhostMode.readGhost(')
cm=(java/'tgnet/ConnectionsManager.java').read_text()
cm=cm[cm.index('    private void sendRequestInternal('):]
assert cm.index('JgGhostMode.suppressRequest(')<cm.index('serializeToStream(')
assert 'onComplete.run(null, error)' in cm and 'onCompleteTimestamp.run(null, error, 0)' in cm
sh=(java/'messenger/SendMessagesHelper.java').read_text()
assert sh.count('jgGhostUploaded(message, media, (Long) args[5])')==7
assert 'false, message.scheduled ? 1 : 0, 0);' in sh
print('PASS source integration: local-read work precedes remote gate, central guard precedes serialization, caller cleanup, exact main-upload hooks and scheduled group storage')

uc=(java/'messenger/UserConfig.java').read_text()
transition=uc[uc.index('    public void setCurrentUser('):uc.index('    private void checkPremiumSelf(')]
assert transition.index('seedGhostForNewAccount()')<transition.index('currentUser = user')
restore=uc[uc.index('    loadConfig()'):uc.index('    public boolean isConfigLoaded()')]
assert 'seedGhostForNewAccount' not in restore
print('PASS pre-login source/host: bootstrap default OFF, seed once before activation, existing-account load unchanged, explicit preferences preserved')
