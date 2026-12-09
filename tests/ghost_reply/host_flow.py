"""Exercise the production transport helper with controlled native RPC/storage owners, not a Telegram server."""
from pathlib import Path
import subprocess, tempfile
root=Path(__file__).resolve().parents[2]
d=Path(tempfile.mkdtemp(prefix='jg-reply-'))
def put(path,text):
 p=d/path;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(text)
put('org/telegram/messenger/JgDeletedReply.java',(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgDeletedReply.java').read_text())
put('android/util/Base64.java','''package android.util; public class Base64 {public static int NO_WRAP=2;public static String encodeToString(byte[] b,int f){return java.util.Base64.getEncoder().encodeToString(b);}public static byte[] decode(String b,int f){return java.util.Base64.getDecoder().decode(b);}}''')
put('org/telegram/tgnet/SerializedData.java','''package org.telegram.tgnet;import java.io.*;public class SerializedData {ByteArrayOutputStream b=new ByteArrayOutputStream();DataOutputStream o=new DataOutputStream(b);DataInputStream i;public SerializedData(){}public SerializedData(byte[] b){i=new DataInputStream(new ByteArrayInputStream(b));}public byte[] toByteArray(){return b.toByteArray();}public void cleanup(){}public void writeInt32(int v){try{o.writeInt(v);}catch(Exception e){throw new RuntimeException(e);}}public int readInt32(boolean e){try{return i.readInt();}catch(Exception x){throw new RuntimeException(x);}}public void writeInt64(long v){try{o.writeLong(v);}catch(Exception e){throw new RuntimeException(e);}}public long readInt64(boolean e){try{return i.readLong();}catch(Exception x){throw new RuntimeException(x);}}public void writeString(String v){try{byte[] s=v.getBytes(java.nio.charset.StandardCharsets.UTF_8);o.writeInt(s.length);o.write(s);}catch(Exception e){throw new RuntimeException(e);}}public String readString(boolean e){try{int n=i.readInt();if(n<0||n>131072)throw new RuntimeException();return new String(i.readNBytes(n),java.nio.charset.StandardCharsets.UTF_8);}catch(Exception x){throw new RuntimeException(x);}}}''')
put('org/telegram/tgnet/TLObject.java','package org.telegram.tgnet;public class TLObject {}')
put('org/telegram/tgnet/TLRPC.java','''package org.telegram.tgnet;import java.util.*;public class TLRPC {
public static int MESSAGE_FLAG_HAS_ENTITIES=128,MESSAGE_FLAG_REPLY=8,MESSAGE_FLAG_HAS_FROM_ID=256;
public static class User{public long id,access_hash;public String name;}
public static class Chat{public long id;public boolean channel;}
public static class Peer{public long user_id,chat_id,channel_id;}
public static class InputUser{public long user_id,access_hash;}
public static class InputPeer{public long user_id,chat_id,channel_id;}
public static class InputReplyTo{}
public static class TL_inputReplyToMessage extends InputReplyTo{public InputPeer reply_to_peer_id;public int reply_to_msg_id,top_msg_id,flags,quote_offset;public String quote_text;public ArrayList<MessageEntity> quote_entities;}
public static class MessageReplyHeader{public int reply_to_msg_id,reply_to_top_id,flags;public boolean forum_topic,quote;public String quote_text;public ArrayList<MessageEntity> quote_entities;public Peer reply_to_peer_id;public FwdHeader reply_from;}
public static class FwdHeader{public Peer from_id;}public static class TL_messageReplyHeader extends MessageReplyHeader{}
public static class WebPage{}public static class MessageMedia{}public static class TL_messageMediaEmpty extends MessageMedia{}public static class TL_messageMediaWebPage extends MessageMedia{}
public static class Message extends TLObject{public int id,flags,date;public boolean out;public Peer peer_id;public long dialog_id;public String message;public Peer from_id;public MessageMedia media;public Object action;
public void serializeToStream(SerializedData d){d.writeInt32(this instanceof TL_messageService?1:0);d.writeInt32(id);d.writeInt32(date);d.writeInt64(from_id==null?0:from_id.user_id);d.writeString(message==null?"":message);d.writeInt32(action instanceof TL_messageActionEmpty?0:1);}
public static Message TLdeserialize(SerializedData d,int c,boolean e){Message m=c==1?new TL_messageService():new TL_message();m.id=d.readInt32(true);m.date=d.readInt32(true);m.from_id=new Peer();m.from_id.user_id=d.readInt64(true);m.message=d.readString(true);m.action=d.readInt32(true)==0?new TL_messageActionEmpty():new TL_messageActionPinMessage();return m;}public MessageReplyHeader reply_to;public HashMap<String,String> params;public ArrayList<MessageEntity> entities=new ArrayList<>();}
public static class TL_messageService extends Message{}public static class TL_messageActionEmpty{}public static class TL_messageActionPinMessage{}public static class TL_message extends Message{}public static class TL_messageEmpty extends Message{}
public static class messages_Messages extends TLObject{public ArrayList<Message> messages=new ArrayList<>();public ArrayList<User> users=new ArrayList<>();public ArrayList<Chat> chats=new ArrayList<>();}
public static class TL_messages_getMessages extends TLObject{public ArrayList<Integer> id=new ArrayList<>();}
public static class TL_channels_getMessages extends TLObject{public Object channel;public ArrayList<Integer> id=new ArrayList<>();}
public static class TL_messages_sendMessage extends TLObject{public String message;public ArrayList<MessageEntity> entities;public InputReplyTo reply_to;public InputPeer peer=new InputPeer();public int flags;public long random_id=12345;}
public static class TL_messages_editMessage extends TLObject{public String message;public ArrayList<MessageEntity> entities;public InputPeer peer;public int id,flags;public boolean no_webpage;}
public static class TL_error{public String text;public TL_error(String s){text=s;}}
public static class Updates extends TLObject{}public static class TL_updateShortSentMessage extends TLObject{}
public static class MessageEntity{public int offset,length;public String url;static Map<Integer,Class<?>> types=new HashMap<>();public void serializeToStream(SerializedData d){int c=getClass().getName().hashCode();types.put(c,getClass());d.writeInt32(c);d.writeInt32(offset);d.writeInt32(length);d.writeString(url==null?"":url);d.writeInt64(this instanceof TL_messageEntityMentionName?((TL_messageEntityMentionName)this).user_id:this instanceof TL_inputMessageEntityMentionName?((TL_inputMessageEntityMentionName)this).user_id.user_id:0);d.writeInt64(this instanceof TL_inputMessageEntityMentionName?((TL_inputMessageEntityMentionName)this).user_id.access_hash:0);}public static MessageEntity TLdeserialize(SerializedData d,int c,boolean e){try{MessageEntity m=(MessageEntity)types.get(c).getConstructor().newInstance();m.offset=d.readInt32(true);m.length=d.readInt32(true);m.url=d.readString(true);long id=d.readInt64(true),hash=d.readInt64(true);if(m instanceof TL_messageEntityMentionName)((TL_messageEntityMentionName)m).user_id=id;if(m instanceof TL_inputMessageEntityMentionName){((TL_inputMessageEntityMentionName)m).user_id=new InputUser();((TL_inputMessageEntityMentionName)m).user_id.user_id=id;((TL_inputMessageEntityMentionName)m).user_id.access_hash=hash;}return m;}catch(Exception x){throw new RuntimeException(x);}}}
public static class TL_messageEntityMentionName extends MessageEntity{public long user_id;}public static class TL_inputMessageEntityMentionName extends MessageEntity{public InputUser user_id;}public static class TL_messageEntityTextUrl extends MessageEntity{}public static class TL_messageEntityBlockquote extends MessageEntity{}public static class TL_messageEntityCustomEmoji extends MessageEntity{}public static class TL_messageEntityBold extends MessageEntity{}public static class TL_messageEntityPre extends MessageEntity{}public static class TL_messageEntityCode extends MessageEntity{}public static class TL_messageEntityFormattedDate extends MessageEntity{}
}''')
put('org/telegram/tgnet/ConnectionsManager.java','''package org.telegram.tgnet;import java.util.*;public class ConnectionsManager{public interface Callback{void run(TLObject r,TLRPC.TL_error e);}public ArrayList<TLObject> requests=new ArrayList<>();public ArrayList<Callback> callbacks=new ArrayList<>();static ConnectionsManager[] all={new ConnectionsManager(),new ConnectionsManager(),new ConnectionsManager(),new ConnectionsManager()};public static ConnectionsManager getInstance(int a){return all[a];}public int sendRequest(TLObject r,Callback c){requests.add(r);callbacks.add(c);return requests.size();}public void cancelRequest(int r,boolean f){}public void complete(TLObject r,TLRPC.TL_error e){callbacks.get(callbacks.size()-1).run(r,e);}public void clear(){requests.clear();callbacks.clear();}}''')
put('org/telegram/ui/Components/BulletinFactory.java','package org.telegram.ui.Components;public class BulletinFactory{public static BulletinFactory global(){return new BulletinFactory();}public BulletinFactory createErrorBulletin(String s){return this;}public void show(){}}')
put('org/telegram/ui/ChatActivity.java','''package org.telegram.ui;import org.telegram.messenger.*;import org.telegram.tgnet.*;import java.util.*;public class ChatActivity{public static class ReplyQuote{public static ReplyQuote from(Object m,int a,int b){return new ReplyQuote();}public ArrayList<TLRPC.MessageEntity> getEntities(){return new ArrayList<>();}}}''')
put('org/telegram/messenger/Owners.java','''package org.telegram.messenger;import java.util.*;import org.telegram.tgnet.*;
class UserConfig{static int selectedAccount=0,MAX_ACCOUNT_COUNT=4;static long[] ids={100,200,300,400};int a;UserConfig(int a){this.a=a;}static UserConfig getInstance(int a){return new UserConfig(a);}long getClientUserId(){return ids[a];}boolean isPremium(){return false;}}
class JgGhostMode{static boolean[] bots=new boolean[4];static boolean isBotSession(int a){return bots[a];}}
class JgSettingsStore{static boolean enabled=true;static boolean deletedMessagesEnabled(int a){return enabled;}}
class DialogObject{static long getPeerDialogId(TLRPC.InputPeer p){return p.user_id!=0?p.user_id:-p.channel_id;}static boolean isEncryptedDialog(long d){return d>999999999999L;}}
class ChatObject{static boolean isChannel(TLRPC.Chat c){return c!=null&&c.channel;}}
class R{static class string{static int JgDeletedReplyUnknownAuthor=1,JgDeletedReplyQuoteUnverified=2;}}
class LocaleController{static String getString(int i){return "Unknown author";}}
class UserObject{static String getUserName(TLRPC.User u){return u.name;}}
class MessagesController{static MessagesController[] all={new MessagesController(),new MessagesController(),new MessagesController(),new MessagesController()};Map<Long,TLRPC.User> users=new HashMap<>();Map<Long,TLRPC.Chat> chats=new HashMap<>();static class IntValue{int v;IntValue(int v){this.v=v;}int get(){return v;}}static class Config{IntValue quoteLengthMax=new IntValue(1024),todoTitleLengthMax=new IntValue(32),todoItemLengthMax=new IntValue(64),todoItemsMax=new IntValue(30);}Config config=new Config();int limit=4096,updates;static MessagesController getInstance(int a){return all[a];}String getFullName(long id){return users.containsKey(id)?users.get(id).name:null;}TLRPC.User getUser(long id){return users.get(id);}TLRPC.InputUser getInputUser(TLRPC.User u){TLRPC.InputUser v=new TLRPC.InputUser();v.user_id=u.id;v.access_hash=u.access_hash;return v;}TLRPC.Chat getChat(long id){return chats.get(id);}TLRPC.InputPeer getInputPeer(long id){var p=new TLRPC.InputPeer();p.user_id=id;return p;}TLRPC.Peer getPeer(long id){var p=new TLRPC.Peer();p.user_id=id;return p;}Object getInputChannel(long id){return id;}int getMaxMessageLength(){return limit;}void putUser(TLRPC.User u,boolean c){users.put(u.id,u);}void putChats(ArrayList<TLRPC.Chat> c,boolean cache){for(var x:c)chats.put(x.id,x);}void processUpdates(TLRPC.Updates u,boolean b){updates++;}}
class MessageObject{CharSequence messageText;int currentAccount;TLRPC.Message messageOwner;boolean jgDeleted,scheduled,contentNeverLoaded;String jgMediaType;MessageObject replyMessageObject;MessageObject(int a,TLRPC.Message m,boolean b,boolean c){currentAccount=a;messageOwner=m;}int getId(){return messageOwner.id;}long getDialogId(){return getDialogId(messageOwner);}static long getDialogId(TLRPC.Message m){return m.dialog_id;}long getFromChatId(){return getFromChatId(messageOwner);}static long getPeerId(TLRPC.Peer p){return p==null?0:p.user_id!=0?p.user_id:-p.channel_id;}static long getFromChatId(TLRPC.Message m){return m.from_id==null?0:m.from_id.user_id!=0?m.from_id.user_id:-m.from_id.channel_id;}boolean isEphemeral(){return false;}void applyNewText(){}}
class MessagesStorage{static int writes;static java.util.Map<Long,TLRPC.User> peers=new HashMap<>();static class Queue{void postRunnable(Runnable r){r.run();}}Queue getStorageQueue(){return new Queue();}TLRPC.User getUser(long id){return peers.get(id);}static MessagesStorage getInstance(int a){return new MessagesStorage();}void putMessages(ArrayList<TLRPC.Message> m,boolean a,boolean b,boolean c,int d,int e,int f){writes++;}}
class NotificationCenter{static int replaceMessagesObjects=1;static NotificationCenter getInstance(int a){return new NotificationCenter();}void postNotificationName(int id,Object...v){}}
class AndroidUtilities{static ArrayList<Runnable> timers=new ArrayList<>();static void runOnUIThread(Runnable r){r.run();}static void runOnUIThread(Runnable r,int delay){timers.add(r);}static void cancelRunOnUIThread(Runnable r){timers.remove(r);}static void timeout(){var t=new ArrayList<>(timers);timers.clear();for(var r:t)r.run();}}
class JgLog{static ArrayList<String> logs=new ArrayList<>();static void force(String s){logs.add(s);}static void w(String s){logs.add(s);}}
class SendMessagesHelper{static ArrayList<SendMessageParams> sent=new ArrayList<>();static SendMessagesHelper getInstance(int a){return new SendMessagesHelper();}void sendMessage(SendMessageParams p){sent.add(p);}TLRPC.InputReplyTo createReplyInput(TLRPC.InputPeer peer,int id,int top,Object q){var r=new TLRPC.TL_inputReplyToMessage();r.reply_to_msg_id=id;r.top_msg_id=top;r.flags=1;return r;}static class SendMessageParams{Object webPage,mediaWebPage;boolean searchLinks;String message;long peer,payStars,monoForumPeer,effect_id;MessageObject replyToMsg,replyToTopMsg;ArrayList<TLRPC.MessageEntity> entities;HashMap<String,String> params;Object replyMarkup,sendAnimationData,sendMessageChatArguments,suggestionParams;boolean notify,updateStickersOrder,invert_media;int scheduleDate,scheduleRepeatPeriod;static SendMessageParams of(String s,long p,MessageObject reply,MessageObject top,Object page,boolean search,ArrayList<TLRPC.MessageEntity> ents,Object mark,HashMap<String,String> meta,boolean notify,int date,int repeat,Object anim,boolean stickers){var r=new SendMessageParams();r.message=s;r.peer=p;r.replyToMsg=reply;r.replyToTopMsg=top;r.webPage=page;r.searchLinks=search;r.entities=ents;r.params=meta;r.replyMarkup=mark;r.notify=notify;r.scheduleDate=date;r.scheduleRepeatPeriod=repeat;r.sendAnimationData=anim;r.updateStickersOrder=stickers;return r;}}}
''')
put('org/telegram/messenger/Test.java','''package org.telegram.messenger;import java.util.*;import org.telegram.tgnet.*;public class Test{
static void check(boolean b){if(!b)throw new AssertionError();}static TLRPC.Peer author(long id){var p=new TLRPC.Peer();p.user_id=id;return p;}static MessageObject ghost(int a,long did,int mid,String text){var m=new TLRPC.TL_message();m.id=mid;m.dialog_id=did;m.from_id=author(77);m.message=text;var o=new MessageObject(a,m,false,false);o.jgDeleted=true;return o;}static SendMessagesHelper.SendMessageParams answer(String s){var p=new SendMessagesHelper.SendMessageParams();p.message=s;p.peer=77;p.notify=true;p.payStars=2;p.effect_id=9;p.scheduleRepeatPeriod=5;p.entities=new ArrayList<>();return p;}
static TLRPC.messages_Messages result(TLRPC.Message m){var r=new TLRPC.messages_Messages();r.messages.add(m);return r;}
static MessageObject pending(SendMessagesHelper.SendMessageParams p){var m=new TLRPC.TL_message();m.id=-1;m.dialog_id=p.peer;m.from_id=author(100);m.message=p.message;m.entities=p.entities;m.params=p.params==null?new HashMap<>():new HashMap<>(p.params);return new MessageObject(0,m,false,false);}
static TLRPC.TL_messages_sendMessage wire(MessageObject o){var r=new TLRPC.TL_messages_sendMessage();r.message=o.messageOwner.message;r.entities=o.messageOwner.entities;r.flags=8;return r;}
static void clear(){SendMessagesHelper.sent.clear();ConnectionsManager.getInstance(0).clear();JgLog.logs.clear();}
public static void main(String[] args){var u=new TLRPC.User();u.id=77;u.access_hash=444;u.name="Local contact Александр";MessagesController.getInstance(0).users.put(77L,u);
// Retained system action: localized native text (raw service.message empty), compatible wire body and real author.
var serviceTL=new TLRPC.TL_messageService();serviceTL.id=70;serviceTL.dialog_id=77;serviceTL.from_id=author(77);serviceTL.message="";serviceTL.action=new TLRPC.TL_messageActionPinMessage();
var service=new MessageObject(0,serviceTL,false,false);service.jgDeleted=true;service.messageText="Александр закрепил сообщение 😀";
check(JgDeletedReply.isDeletedService(0,service)&&!JgDeletedReply.isText(0,service));check(!JgDeletedReply.isDeletedService(1,service));
var snapshot=JgDeletedReply.composerSnapshot(0,service);check(snapshot.messageOwner!=serviceTL&&snapshot.messageOwner.action!=serviceTL.action&&snapshot.messageOwner instanceof TLRPC.TL_messageService);check(snapshot.messageText.toString().equals(service.messageText.toString()));
service.messageText="changed live display";check(snapshot.messageText.toString().equals("Александр закрепил сообщение 😀"));
var serviceAnswer=answer("Да, вижу 😀");serviceAnswer.scheduleRepeatPeriod=0;check(JgDeletedReply.send(0,snapshot,serviceAnswer));var serviceSend=SendMessagesHelper.sent.get(0);check(serviceSend.message.equals(u.name+"\\nАлександр закрепил сообщение 😀\\n\\nДа, вижу 😀"));
check(serviceSend.replyToMsg==null&&serviceSend.params==null);check(serviceSend.entities.stream().anyMatch(e->e instanceof TLRPC.TL_messageEntityBlockquote));check(serviceSend.entities.stream().anyMatch(e->e instanceof TLRPC.TL_inputMessageEntityMentionName));
var servicePending=pending(serviceSend);check(!JgDeletedReply.prepareRequest(0,wire(servicePending),servicePending,()->{}));check(ConnectionsManager.getInstance(0).requests.isEmpty());check(JgDeletedReply.fallbackLength(0,snapshot,serviceAnswer.message)==serviceSend.message.length());
JgSettingsStore.enabled=false;check(!JgDeletedReply.send(0,snapshot,answer("OFF")));JgSettingsStore.enabled=true;snapshot.contentNeverLoaded=true;check(!JgDeletedReply.send(0,snapshot,answer("unknown")));snapshot.contentNeverLoaded=false;
snapshot.messageOwner.action=new TLRPC.TL_messageActionEmpty();check(!JgDeletedReply.isDeletedService(0,snapshot));snapshot.messageOwner.action=new TLRPC.TL_messageActionPinMessage();
// UTF-16 chunk boundaries and answer formatting use the SAME transport as ordinary deleted text.
MessagesController.getInstance(0).limit=32;clear();check(JgDeletedReply.send(0,snapshot,answer("длинный ответ 😀 ".repeat(12))));check(SendMessagesHelper.sent.size()>1);for(var part:SendMessagesHelper.sent){check(part.replyToMsg==null&&part.message.length()<=32);check(part.params==null);}
MessagesController.getInstance(0).limit=4096;clear();
var source=ghost(0,77,8,"Привет, 😀 как дела?");var params=answer("Всё **отлично**! 😀");var bold=new TLRPC.TL_messageEntityBold();bold.offset=0;bold.length=6;source.messageOwner.entities.add(bold);
var custom=new TLRPC.TL_messageEntityCustomEmoji();custom.offset=8;custom.length=2;source.messageOwner.entities.add(custom);
var body=JgDeletedReply.fallback(0,source,params);check(body.text.equals(u.name+"\\n"+source.messageOwner.message+"\\n\\n"+params.message));check(((TLRPC.TL_inputMessageEntityMentionName)body.entities.get(1)).user_id.user_id==77);check(bold.offset==0);check(body.entities.stream().noneMatch(e->e instanceof TLRPC.TL_messageEntityCustomEmoji));
var unknown=ghost(0,77,9,"unknown");unknown.messageOwner.from_id=author(99);var missing=JgDeletedReply.fallback(0,unknown,params);check(missing.text.startsWith("Unknown author\\n"));check(missing.entities.size()==2);
source.contentNeverLoaded=true;check(!JgDeletedReply.isDeletedText(0,source));source.contentNeverLoaded=false;source.jgMediaType="photo";check(!JgDeletedReply.isDeletedText(0,source));source.jgMediaType=null;
var snap=JgDeletedReply.composerSnapshot(0,source);check(snap.jgDeleted&&snap.messageOwner!=source.messageOwner&&snap.messageOwner.entities.get(0)!=bold&&snap.messageOwner.message.equals(source.messageOwner.message));
source.jgDeleted=false;check(!JgDeletedReply.send(0,source,params));source.jgDeleted=true;check(!JgDeletedReply.send(1,source,params));JgSettingsStore.enabled=false;check(!JgDeletedReply.send(0,source,params));JgSettingsStore.enabled=true;
// Unicode boundaries, complete text and entity coverage, long quote/answer and native paid/scheduled flags.
String longText="abc😀".repeat(2200);var p=answer(longText);var full=JgDeletedReply.fallback(0,source,p);var parts=JgDeletedReply.split(full,64);String joined="";for(var part:parts){check(part.text.length()<=64);check(!Character.isHighSurrogate(part.text.charAt(part.text.length()-1)));for(var e:part.entities)check(e.offset>=0&&e.length>0&&e.offset+e.length<=part.text.length());joined+=part.text;}check(joined.equals(full.text));check(JgDeletedReply.countParts(full.text.length(),64)>=parts.size());check(JgDeletedReply.send(0,source,p));check(SendMessagesHelper.sent.size()>2);for(var part:SendMessagesHelper.sent)check(part.replyToMsg==null&&part.payStars==2&&part.notify&&part.scheduleRepeatPeriod==5);
clear();check(JgDeletedReply.send(0,source,params));check(ConnectionsManager.getInstance(0).requests.isEmpty());var out=pending(SendMessagesHelper.sent.get(0));check(out.messageOwner.params.containsKey("jg_deleted_reply_source_v1"));var req=wire(out);int[] resumed={0};check(JgDeletedReply.prepareRequest(0,req,out,()->resumed[0]++));var empty=new TLRPC.TL_messageEmpty();empty.id=8;empty.dialog_id=77;ConnectionsManager.getInstance(0).complete(result(empty),null);check(resumed[0]==1&&req.reply_to!=null&&req.message.equals(params.message));check(!out.messageOwner.params.containsKey("jg_deleted_reply_source_v1"));check(AndroidUtilities.timers.isEmpty());
// Server-present path is a real quote request; deletion between lookup/send retries once with same random ID.
clear();JgDeletedReply.send(0,source,params);out=pending(SendMessagesHelper.sent.get(0));req=wire(out);check(JgDeletedReply.prepareRequest(0,req,out,()->{}));ConnectionsManager.getInstance(0).complete(result(source.messageOwner),null);check(req.message.equals(params.message));var input=(TLRPC.TL_inputReplyToMessage)req.reply_to;check(input.reply_to_msg_id==8&&input.quote_text.equals(source.messageOwner.message));check((input.flags&4)!=0&&(input.flags&16)!=0);long random=req.random_id;check(!JgDeletedReply.retryRejected(0,req,out,new TLRPC.TL_error("FLOOD_WAIT_3")));check(JgDeletedReply.retryRejected(0,req,out,new TLRPC.TL_error("REPLY_MESSAGE_ID_INVALID")));check(req.random_id==random&&req.reply_to==null&&req.message.equals(body.text)&&out.messageOwner.reply_to==null);check(!JgDeletedReply.retryRejected(0,req,out,new TLRPC.TL_error("REPLY_MESSAGE_ID_INVALID")));
source.messageOwner.id=18;
// An already rejected true original ID must not be sent again, even for a fresh answer.
clear();source.messageOwner.id=8;JgDeletedReply.send(0,source,params);out=pending(SendMessagesHelper.sent.get(0));req=wire(out);JgDeletedReply.prepareRequest(0,req,out,()->{});ConnectionsManager.getInstance(0).complete(result(source.messageOwner),null);check(req.reply_to==null&&req.message.equals(body.text));source.messageOwner.id=18;
// logs (12): missing mid=127, quote flags=20, actual error absent from v27's fallback classifier.
var quotedInvalid = new TLRPC.TL_error("QUOTED_MESSAGE_INVALID");
if (!JgDeletedReply.isReplyError(quotedInvalid)) throw new AssertionError("logs (12): QUOTED_MESSAGE_INVALID must enter the scoped fallback");
clear(); source.messageOwner.id=127;
JgDeletedReply.send(0,source,params); out=pending(SendMessagesHelper.sent.get(0)); req=wire(out);
check(JgDeletedReply.prepareRequest(0,req,out,()->{}));
ConnectionsManager.getInstance(0).complete(result(new TLRPC.TL_messageEmpty()),null);
check(((TLRPC.TL_inputReplyToMessage)req.reply_to).flags==20);
// A v27 failed pending row reloaded through stock retry has fallback params/header but no SOURCE marker.
var saved=new TLRPC.TL_message(); saved.id=out.getId(); saved.dialog_id=out.getDialogId();
saved.from_id=out.messageOwner.from_id; saved.message=out.messageOwner.message;
saved.entities=new ArrayList<>(out.messageOwner.entities); saved.params=new HashMap<>(out.messageOwner.params);
saved.reply_to=out.messageOwner.reply_to;
var savedReply=req.reply_to; int savedId=out.getId(); long savedRandom=req.random_id;
check(!saved.params.containsKey("jg_deleted_reply_source_v1"));
check(JgDeletedReply.retryRejected(0,req,out,quotedInvalid));
check(req.random_id==savedRandom && out.getId()==savedId && req.reply_to==null);
check(req.message.equals(body.text) && req.entities.stream().anyMatch(e->e instanceof TLRPC.TL_inputMessageEntityMentionName));
check(!JgDeletedReply.retryRejected(0,req,out,quotedInvalid) && SendMessagesHelper.sent.size()==1);
var reloaded=new MessageObject(0,saved,false,false); var replay=wire(reloaded);
replay.reply_to=savedReply; replay.random_id=savedRandom; replay.flags|=1;
check(!JgDeletedReply.prepareRequest(0,replay,reloaded,()->{}));
check(JgDeletedReply.retryRejected(0,replay,reloaded,quotedInvalid));
check(replay.random_id==savedRandom && reloaded.getId()==savedId && replay.reply_to==null && replay.message.equals(body.text));
check(!JgDeletedReply.retryRejected(0,replay,reloaded,quotedInvalid));
clear(); JgDeletedReply.send(0,source,params); out=pending(SendMessagesHelper.sent.get(0)); req=wire(out);
JgDeletedReply.prepareRequest(0,req,out,()->{}); ConnectionsManager.getInstance(0).complete(result(new TLRPC.TL_messageEmpty()),null);
check(req.reply_to==null && req.message.equals(body.text)); source.messageOwner.id=18;
System.out.println("PASS: logs (12) exact quote rejection, same local/random ID, full body/real mention, once-only fallback, restored v27 pending retry and rejected-ID cache");
// Optimistic header is NOT evidence; actual read-back missing quote edits same message, never resends.
clear();JgDeletedReply.send(0,source,params);out=pending(SendMessagesHelper.sent.get(0));req=wire(out);JgDeletedReply.prepareRequest(0,req,out,()->{});ConnectionsManager.getInstance(0).complete(result(source.messageOwner),null);var sent=ghost(0,77,88,params.message).messageOwner;JgDeletedReply.verifySent(0,req,out,new TLRPC.TL_updateShortSentMessage(),sent);check(ConnectionsManager.getInstance(0).requests.get(1) instanceof TLRPC.TL_messages_getMessages);ConnectionsManager.getInstance(0).complete(result(sent),null);var edit=(TLRPC.TL_messages_editMessage)ConnectionsManager.getInstance(0).requests.get(2);check(edit.id==88&&edit.message.equals(body.text)&&SendMessagesHelper.sent.size()==1);ConnectionsManager.getInstance(0).complete(new TLRPC.Updates(),null);check(MessagesController.getInstance(0).updates==1);
// Native server header distinguishes full reply / quote-only output; unrelated manual edits are never overwritten.
sent.reply_to=new TLRPC.TL_messageReplyHeader();sent.reply_to.quote_text=source.messageOwner.message;sent.reply_to.reply_to_msg_id=18;JgDeletedReply.verifySent(0,req,out,new TLRPC.Updates(),sent);check(JgLog.logs.stream().anyMatch(l->l.contains("variant=1 server=HEADER_CONFIRMED")));sent.reply_to.reply_to_msg_id=0;sent.reply_to.reply_from=new TLRPC.FwdHeader();sent.reply_to.reply_from.from_id=author(77);JgDeletedReply.verifySent(0,req,out,new TLRPC.Updates(),sent);check(JgLog.logs.stream().anyMatch(l->l.contains("variant=2 server=HEADER_CONFIRMED")));int n=ConnectionsManager.getInstance(0).requests.size();sent.message="manually edited";JgDeletedReply.verifySent(0,req,out,new TLRPC.Updates(),sent);check(ConnectionsManager.getInstance(0).requests.size()==n);
// A quote on an already missing source without a real server author origin is not a successful native reply.
clear();source.messageOwner.id=38;JgDeletedReply.send(0,source,params);out=pending(SendMessagesHelper.sent.get(0));req=wire(out);JgDeletedReply.prepareRequest(0,req,out,()->{});ConnectionsManager.getInstance(0).complete(result(new TLRPC.TL_messageEmpty()),null);sent=ghost(0,77,188,params.message).messageOwner;sent.reply_to=new TLRPC.TL_messageReplyHeader();sent.reply_to.reply_to_msg_id=38;sent.reply_to.quote_text=source.messageOwner.message;JgDeletedReply.verifySent(0,req,out,new TLRPC.Updates(),sent);check(ConnectionsManager.getInstance(0).requests.get(1) instanceof TLRPC.TL_messages_editMessage);check(SendMessagesHelper.sent.size()==1);source.messageOwner.id=18;
// Corrupted persisted internal metadata does not crash or inject an invalid reply.
clear();JgDeletedReply.send(0,source,params);out=pending(SendMessagesHelper.sent.get(0));out.messageOwner.params.put("jg_deleted_reply_source_v1","%%invalid%%");req=wire(out);check(!JgDeletedReply.prepareRequest(0,req,out,()->{}));out.messageOwner.params.put("jg_deleted_reply_fallback_v1","%%invalid%%");JgDeletedReply.verifySent(0,req,out,new TLRPC.Updates(),sent);check(ConnectionsManager.getInstance(0).requests.isEmpty());
// Other dialog with same mid cannot be replied to; callback after timeout/session change cannot send twice.
clear();JgDeletedReply.send(0,source,params);out=pending(SendMessagesHelper.sent.get(0));req=wire(out);int[] calls={0};JgDeletedReply.prepareRequest(0,req,out,()->calls[0]++);var other=ghost(0,99,18,source.messageOwner.message);ConnectionsManager.getInstance(0).complete(result(other.messageOwner),null);check(calls[0]==1&&req.reply_to==null);
clear();JgDeletedReply.send(0,source,params);out=pending(SendMessagesHelper.sent.get(0));req=wire(out);calls[0]=0;JgDeletedReply.prepareRequest(0,req,out,()->calls[0]++);AndroidUtilities.timeout();ConnectionsManager.getInstance(0).complete(result(source.messageOwner),null);check(calls[0]==1&&req.reply_to==null);
clear();JgDeletedReply.send(0,source,params);out=pending(SendMessagesHelper.sent.get(0));req=wire(out);calls[0]=0;JgDeletedReply.prepareRequest(0,req,out,()->calls[0]++);UserConfig.ids[0]=555;ConnectionsManager.getInstance(0).complete(result(source.messageOwner),null);check(calls[0]==0);UserConfig.ids[0]=100;
// Memory cache miss is hydrated from the existing native user database; names and real mentions survive fallback.
clear();source.messageOwner.id=28;MessagesController.getInstance(0).users.remove(77L);MessagesStorage.peers.put(77L,u);JgDeletedReply.send(0,source,answer("native stored user"));out=pending(SendMessagesHelper.sent.get(0));req=wire(out);check(req.message.startsWith("Unknown author"));JgDeletedReply.prepareRequest(0,req,out,()->{});check(req.message.startsWith(u.name));check(req.entities.stream().anyMatch(e->e instanceof TLRPC.TL_inputMessageEntityMentionName));ConnectionsManager.getInstance(0).complete(result(new TLRPC.TL_messageEmpty()),null);check(JgDeletedReply.retryRejected(0,req,out,new TLRPC.TL_error("REPLY_TO_INVALID")));check(req.message.startsWith(u.name));source.messageOwner.id=18;
// Bot retained replies: locally hydrate author, preserve full body/entities and topic,
// send once with no deleted-ID probe; a short ACK must not issue getMessages.
clear();JgGhostMode.bots[0]=true;
MessagesController.getInstance(0).users.remove(77L);MessagesStorage.peers.put(77L,u);
JgDeletedReply.send(0,source,answer("bot retained answer"));out=pending(SendMessagesHelper.sent.get(0));req=wire(out);
var topic=new TLRPC.TL_inputReplyToMessage();topic.reply_to_msg_id=50;req.reply_to=topic;
int[] botResumes={0};check(JgDeletedReply.prepareRequest(0,req,out,()->botResumes[0]++));
check(botResumes[0]==1&&ConnectionsManager.getInstance(0).requests.isEmpty()&&AndroidUtilities.timers.isEmpty());
check(req.reply_to==topic&&req.message.startsWith(u.name)&&req.message.contains(source.messageOwner.message)&&req.message.endsWith("bot retained answer"));
check(req.entities.stream().anyMatch(e->e instanceof TLRPC.TL_inputMessageEntityMentionName));
check(!out.messageOwner.params.containsKey("jg_deleted_reply_source_v1"));
check(!JgDeletedReply.prepareRequest(0,req,out,()->botResumes[0]++));check(botResumes[0]==1);
sent=ghost(0,77,288,req.message).messageOwner;
JgDeletedReply.verifySent(0,req,out,new TLRPC.TL_updateShortSentMessage(),sent);
check(ConnectionsManager.getInstance(0).requests.isEmpty());
check(JgLog.logs.stream().anyMatch(l->l.contains("ACK_ONLY")));
JgGhostMode.bots[0]=false;
System.out.println("PASS: bot retained reply body/author/entities/topic, no probe/readback, no duplicate, short ACK not claimed as canonical header");
// Bounded admission: the 17th lookup uses its already durable compatible body.
clear();for(int i=0;i<17;i++){JgDeletedReply.send(0,source,answer("a"));out=pending(SendMessagesHelper.sent.get(i));req=wire(out);check(JgDeletedReply.prepareRequest(0,req,out,()->{})==(i<16));}check(ConnectionsManager.getInstance(0).requests.size()==16);AndroidUtilities.timeout();
System.out.println("PASS: production deleted text transport: account/OFF guards, native durable pending rows, real user mention/local name, unknown author safety, UTF-16 lossless split/entities, original/missing/foreign IDs, native quote, explicit rejection once/same random ID, canonical reply/quote/body distinction, stripped-quote edit without duplicate, manual edit guard, timeout/logout/16-bound");}}
''')
subprocess.run(['javac','-d',str(d/'classes')]+[str(p) for p in d.rglob('*.java')],check=True)
subprocess.run(['java','-cp',str(d/'classes'),'org.telegram.messenger.Test'],check=True)

ui=(root/'TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java').read_text()
enter=(root/'TMessagesProj/src/main/java/org/telegram/ui/Components/ChatActivityEnterView.java').read_text()
preview=(root/'TMessagesProj/src/main/java/org/telegram/messenger/MessagePreviewParams.java').read_text()
assert 'replyingMessageObject.getDialogId() == (loadIndex == 0 ? dialog_id : mergeDialogId)' in ui
assert 'composerSnapshot(currentAccount, replyingMessageObject)' in ui and 'profile.setCurrentAccount(currentAccount)' in ui
assert 'MessageObject loaded = index < 0 ? null : messagesDict[index].get(selection.getId())' in ui
assert 'replyMessage.checkEdits(replaceMessageObjects, true)' in preview
assert 'forwardMessages.checkEdits(replaceMessageObjects)' in preview
assert enter.index('JgDeletedReply.send') < enter.index('int whitespaceIndex = -1',enter.index('public boolean processSendingText'))
assert 'SendMessagesHelper.SendMessageParams.of(value[0].toString(), dialog_id' in enter
assert 'single && !(longpress && JgDeletedReply.isDeletedService(currentAccount, message))' in ui
assert 'TL_messageActionSetMessagesTTL && !JgDeletedReply.isDeletedService' in ui
assert 'currentChat == null && JgDeletedReply.isDeletedService' in ui
assert 'JgDeletedReply.isDeletedQuote(' in enter and 'JgDeletedReply.isQuoteSource(' in preview
print('PASS service reply: native action display, detached TL, account/OFF/missing guards, wire blockquote/real mention, no dead reply ID, UTF16 chunks, retained-action menu wiring')
print('PASS: production wiring — dialog/account-bound composer, native loaded draft selection, real profile IDs, reply-only preview guard, pre-chunk dispatch; no archive/schema changes')

assert 'view.setClickable(false); // stock parent handles taps outside this feature' in ui

branch=enter[enter.index('MessageObject replySource = replyingMessageObject;'):enter.index('if (replyingQuote != null && parentFragment',enter.index('MessageObject replySource = replyingMessageObject;'))]
assert branch.index('delegate.prepareMessageSending()') < branch.index('JgDeletedReply.send')
assert branch.index('parentFragment.fallbackFieldPanel()') < branch.index('JgDeletedReply.send')
