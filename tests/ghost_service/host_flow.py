from pathlib import Path
import subprocess
import tempfile

repo = Path(__file__).resolve().parents[2]
src = repo / 'TMessagesProj/src/main/java/org/telegram'
tl = (src / 'tgnet/TLRPC.java').read_text()
capture = (src / 'messenger/JgDeletedCapture.java').read_text()
store = (src / 'messenger/JgDeletedMessagesStore.java').read_text()
media = (src / 'messenger/JgGhostMedia.java').read_text()
ui = (src / 'ui/ChatActivity.java').read_text()
d = Path(tempfile.mkdtemp(prefix='jg-service-flow-'))


def block(s, marker):
    a = s.index(marker)
    i = s.index('{', a) + 1
    depth = 1
    while depth:
        depth += (s[i] == '{') - (s[i] == '}')
        i += 1
    return s[a:i]


def put(path, value):
    f = d / path
    f.parent.mkdir(parents=True, exist_ok=True)
    f.write_text(value)


for name in ['SerializedData', 'InputSerializedData', 'OutputSerializedData', 'AbstractSerializedData', 'TLDataSourceType']:
    put('org/telegram/tgnet/' + name + '.java', (src / ('tgnet/' + name + '.java')).read_text())
put('org/telegram/messenger/BuildVars.java', 'package org.telegram.messenger; public class BuildVars {public static boolean LOGS_ENABLED=true;}')
put('org/telegram/messenger/FileLog.java', 'package org.telegram.messenger; public class FileLog {public static void e(Object o){throw new AssertionError(o);}}')
put('org/telegram/messenger/JgLog.java', 'package org.telegram.messenger; public class JgLog {public static void e(Object o){throw new AssertionError(o);} public static void w(Object o){throw new AssertionError(o);}}')
put('androidx/annotation/Nullable.java', 'package androidx.annotation; public @interface Nullable {}')
# Production SerializedData supplies all byte encoding. Substitute only native allocation.
put('org/telegram/tgnet/NativeByteBuffer.java', '''package org.telegram.tgnet; public class NativeByteBuffer extends SerializedData {
SerializedData reader;public static int released;public NativeByteBuffer(int size){super(size);}public void position(int p){if(p!=0)throw new AssertionError();reader=new SerializedData(toByteArray());}
public int readInt32(boolean e){return reader.readInt32(e);}public long readInt64(boolean e){return reader.readInt64(e);}public String readString(boolean e){return reader.readString(e);}public void reuse(){released++;}}
''')
flags = '\n'.join('public static final int FLAG_%d=1<<%d;' % (i, i) for i in range(32))
put('org/telegram/tgnet/TLObject.java', '''package org.telegram.tgnet; public class TLObject {''' + flags + '''
public static boolean hasFlag(int f,int b){return(f&b)!=0;}public static int setFlag(int f,int b,boolean on){return on?f|b:f&~b;}
public void readParams(InputSerializedData s,boolean e){} public void serializeToStream(OutputSerializedData s){}
public int getObjectSize(){SerializedData s=new SerializedData(true);serializeToStream(s);return s.length();}}
''')
actions = ['TL_messageActionPinMessage', 'TL_messageActionChatEditTitle', 'TL_messageActionChatDeleteUser',
           'TL_messageActionSetMessagesTTL', 'TL_messageActionHistoryClear']
peers = ['TL_peerUser', 'TL_peerChat', 'TL_peerChannel']
dispatch = ''.join('case %s.constructor:r=new %s();break;' % (n, n) for n in actions)
peer_dispatch = ''.join('case %s.constructor:r=new %s();break;' % (n, n) for n in peers)
put('org/telegram/tgnet/TLRPC.java', '''package org.telegram.tgnet;public class TLRPC {
public static final int MESSAGE_FLAG_HAS_FROM_ID=256;
public static class Peer extends TLObject {public long user_id,chat_id,channel_id;public static Peer TLdeserialize(InputSerializedData s,int c,boolean e){Peer r;switch(c){''' + peer_dispatch + '''default:throw new AssertionError(c);}r.readParams(s,e);return r;}}
public static class MessageAction extends TLObject {public String title;public long user_id;public int flags;public static MessageAction TLdeserialize(InputSerializedData s,int c,boolean e){MessageAction r;switch(c){''' + dispatch + '''default:throw new AssertionError(c);}r.readParams(s,e);return r;}}
// Reply-header dependencies are scaffolding; the service's flag and dispatch are production.
public static class MessageReplyHeader extends TLObject {public int id;public static MessageReplyHeader TLdeserialize(InputSerializedData s,int c,boolean e){if(c!=0x6917560b)throw new AssertionError();MessageReplyHeader r=new MessageReplyHeader();r.id=s.readInt32(e);return r;}public void serializeToStream(OutputSerializedData s){s.writeInt32(0x6917560b);s.writeInt32(id);}}
public static class TL_messageReactions extends TLObject {public static TL_messageReactions TLdeserialize(InputSerializedData s,int c,boolean e){throw new AssertionError();}}
public static class Message extends TLObject {public int flags,id,date,ttl_period,ttl,destroyTime;public long dialog_id,grouped_id,random_id,destroyTimeMillis;public Media media;public boolean out,mentioned,media_unread,silent,post,legacy,reactions_are_possible;public Peer from_id,peer_id,saved_peer_id;public MessageReplyHeader reply_to;public TL_messageReactions reactions;public MessageAction action;public String message,attachPath;public void readAttachPath(InputSerializedData s,long id){}public static Message TLdeserialize(InputSerializedData s,int c,boolean e){if(c!=TL_messageService.constructor)throw new AssertionError(c);Message r=new TL_messageService();r.readParams(s,e);return r;}}
public static class Media {public int ttl_seconds;}
public static class TL_messageEmpty extends Message {}
public static class TL_message extends Message {}
''' + '\n'.join(block(tl, '    public static class ' + n + ' ') for n in peers + actions + ['TL_messageService']) + '}')
put('org/telegram/messenger/MessageObject.java', '''package org.telegram.messenger;import org.telegram.tgnet.*;public class MessageObject {public boolean jgDeleted;public long dialog;public TLRPC.Message messageOwner;public long getDialogId(){return dialog;}public static long getDialogId(TLRPC.Message m){return m.dialog_id;}}
''')
put('org/telegram/messenger/DialogObject.java', 'package org.telegram.messenger;public class DialogObject {public static boolean isEncryptedDialog(long id){return id==Long.MIN_VALUE;}}')
put('org/telegram/messenger/UserConfig.java', 'package org.telegram.messenger;public class UserConfig {public long clientUserId;public long getClientUserId(){return clientUserId;}public static UserConfig getInstance(int a){return new UserConfig();}}')
put('org/telegram/messenger/JgDeletedMessagesStore.java', '''package org.telegram.messenger;import org.telegram.tgnet.*;import androidx.annotation.Nullable;public class JgDeletedMessagesStore {
''' + block(store, '    public static byte[] serializeMessage(') + '''
public static JgDeletedMessagesStore getInstance(int a){return new JgDeletedMessagesStore();}public long secretRandomId(long d,int m){return 0;}
public static class DeletedMessage {public int messageId;public byte[] raw;public boolean out;public long senderId,dialogId;}}
''')
put('org/telegram/messenger/JgDeletedIdentity.java', 'package org.telegram.messenger;public class JgDeletedIdentity {public static void restoreOutgoing(int a,org.telegram.tgnet.TLRPC.Message m,boolean o,long s,long d){}}')
policy = (src / 'messenger/JgProtectedContent.java').read_text()
put('org/telegram/messenger/JgProtectedContent.java', '''package org.telegram.messenger;import org.telegram.tgnet.*;public class JgProtectedContent {
static boolean ephemeral(TLRPC.Message m){return false;}
''' + block(policy, '    public static boolean canArchive(') + '}')
put('org/telegram/messenger/JgDeletedCapture.java', '''package org.telegram.messenger;import org.telegram.tgnet.*;public class JgDeletedCapture {
''' + block(capture, '    static CapturedMessage fromMessage(') + block(capture, '    private static boolean isCapturable(') + block(capture, '    private static long getSenderPeerId(') + block(capture, '    public static final class CapturedMessage') + '''
static String describeMessage(TLRPC.Message m){return m.action!=null?"action":"text";}static void attachMediaInfo(CapturedMessage c,TLRPC.Message m){}public static boolean accepts(MessageObject m){return isCapturable(m);}}
''')
prepare = block(media, '    private static JgGhostMedia prepareUncached(')
prepare = prepare[:prepare.index('        if (fromRaw && snapshot.mediaType == null) {')] + 'return new JgGhostMedia(message,null,"LABEL",fromRaw);}'
put('org/telegram/messenger/JgGhostMedia.java', '''package org.telegram.messenger;import org.telegram.tgnet.*;public class JgGhostMedia {
static final int MAX_RAW_BYTES=4*1024*1024;public final TLRPC.Message message;public final String filePath,mode;public final boolean fromRaw;public int retainedTtl;
''' + block(media, '    JgGhostMedia(') + block(media, '    public boolean rendered(') + block(media, '    public boolean mediaExists(') + block(media, '    static TLRPC.Message deserialize(') + prepare + '''
public static JgGhostMedia prepared(byte[] raw){JgDeletedMessagesStore.DeletedMessage s=new JgDeletedMessagesStore.DeletedMessage();s.raw=raw;return prepareUncached(0,s);}}
''')
put('org/telegram/messenger/Test.java', '''package org.telegram.messenger;import org.telegram.tgnet.*;import java.util.*;public class Test {
static void check(boolean b){if(!b)throw new AssertionError();}
public static void main(String[] args){TLRPC.MessageAction[] actions={new TLRPC.TL_messageActionPinMessage(),new TLRPC.TL_messageActionChatEditTitle(),new TLRPC.TL_messageActionChatDeleteUser(),new TLRPC.TL_messageActionSetMessagesTTL(),new TLRPC.TL_messageActionHistoryClear()};
actions[1].title="group title";actions[2].user_id=4000000001L;((TLRPC.TL_messageActionSetMessagesTTL)actions[3]).period=86400;((TLRPC.TL_messageActionSetMessagesTTL)actions[3]).flags=1;((TLRPC.TL_messageActionSetMessagesTTL)actions[3]).auto_setting_from=4000000002L;
for(int i=0;i<actions.length;i++)for(boolean outgoing:new boolean[]{true,false}){TLRPC.TL_messageService m=new TLRPC.TL_messageService();m.id=900+i;m.date=1791667800;m.out=outgoing;m.action=actions[i];m.flags=256|8|33554432;m.ttl_period=86400;m.from_id=new TLRPC.TL_peerUser();m.from_id.user_id=4000000003L;m.peer_id=new TLRPC.TL_peerChannel();m.peer_id.channel_id=4328334106L;m.reply_to=new TLRPC.MessageReplyHeader();m.reply_to.id=899;
MessageObject obj=new MessageObject();obj.dialog=-4328334106L;obj.messageOwner=m;
if(m.action instanceof TLRPC.TL_messageActionHistoryClear){
 check(!JgDeletedCapture.accepts(obj)&&JgDeletedCapture.fromMessage(obj.dialog,m)==null);
 byte[] legacy=JgDeletedMessagesStore.serializeMessage(m);
 JgGhostMedia old=JgGhostMedia.prepared(legacy);
 check(!old.rendered()&&old.message.action instanceof TLRPC.TL_messageActionHistoryClear);
 continue;
}
check(JgDeletedCapture.accepts(obj));JgDeletedCapture.CapturedMessage c=JgDeletedCapture.fromMessage(obj.dialog,m);check(c!=null&&c.messageId==m.id&&c.dialogId==obj.dialog&&c.senderId==4000000003L&&c.msgType.equals("action")&&m.message==null);
JgGhostMedia first=JgGhostMedia.prepared(c.raw);check(first.fromRaw&&first.mode.equals("SERVICE")&&first.rendered()&&!first.mediaExists()&&first.message instanceof TLRPC.TL_messageService&&first.message.action.getClass()==m.action.getClass()&&first.message.from_id.user_id==m.from_id.user_id&&first.message.peer_id.channel_id==m.peer_id.channel_id&&first.message.out==m.out&&first.message.date==m.date&&first.message.reply_to.id==899&&first.message.ttl_period==86400);
JgGhostMedia second=JgGhostMedia.prepared(JgDeletedMessagesStore.serializeMessage(first.message));check(second.message!=first.message&&second.message.action!=first.message.action&&Arrays.equals(c.raw,JgDeletedMessagesStore.serializeMessage(second.message)));
if(i==1)check(second.message.action.title.equals("group title"));if(i==2)check(second.message.action.user_id==4000000001L);if(i==3)check(((TLRPC.TL_messageActionSetMessagesTTL)second.message.action).auto_setting_from==4000000002L);
obj.jgDeleted=true;check(!JgDeletedCapture.accepts(obj));obj.jgDeleted=false;obj.dialog=Long.MIN_VALUE;check(JgDeletedCapture.accepts(obj));obj.dialog=99;obj.messageOwner=new TLRPC.TL_messageEmpty();check(!JgDeletedCapture.accepts(obj)&&JgDeletedCapture.fromMessage(99,obj.messageOwner)==null);}
check(NativeByteBuffer.released==18);System.out.println("PASS: production service TL/SerializedData capture->restore->detached round trip for pin/title/member/TTL and rejection of clear markers; incoming/outgoing, 64-bit peers, ID/date/reply/TTL flags, payload preservation; empty/repeated-ghost guards and secret capture; native buffers released");}}
''')
subprocess.run(['javac', '-d', str(d / 'classes')] + [str(p) for p in d.rglob('*.java')], check=True)
subprocess.run(['java', '-cp', str(d / 'classes'), 'org.telegram.messenger.Test'], check=True)
# Integration contracts complement the executable TL tests; they are not UI runtime tests.
inject = block(ui, '    private boolean jgInjectTombstone(JgDeletedMessagesStore.DeletedMessage tm, int loadIndexLocal, int mediaGroupCount, boolean live)')
assert 'msg.action = null' not in inject
assert 'if (msg.action != null) tombstoneObj.updateMessageText();' in inject
assert 'msg.action != null && tombstoneObj.contentType < 0' in inject
message = (src / 'messenger/MessageObject.java').read_text()
assert 'if (jgDeleted && messageOwner.action == null)' in message
cell = (src / 'ui/Cells/ChatActionCell.java').read_text()
assert 'JgGhostStyle.apply(this, messageObject, jgGhostStyleState)' in block(cell, '    public void setMessageObject(MessageObject messageObject, boolean force)')
assert 'JgGhostStyle.apply(this, currentMessageObject, jgGhostStyleState)' in block(cell, '    public void draw(Canvas canvas)')
assert 'if (message == null || !message.jgDeleted) actionCell.setAlpha(1.0f);' in ui
assert 'existing.messageOwner = prepared.message;' in block(ui, '    private static void jgPointExistingMedia(')
# Owner requested removal of the old badge; retained-state opacity still belongs to JgGhostStyle.
cell = (src / 'ui/Cells/ChatMessageCell.java').read_text()
assert 'drawJgDeletedTrash' not in cell and 'jgDeletedTrashDrawable' not in cell
print('PASS: stock service formatting retained; pin updates after loaded reply attachment; action-cell bind/draw style and regular reuse; invisible protocol actions stay hidden; deleted trash badge removed')
print('Harness:', d)
