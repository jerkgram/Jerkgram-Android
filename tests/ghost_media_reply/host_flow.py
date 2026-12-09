"""Execute production staging/planning/link code with controlled native owners; no real Telegram sends."""
from pathlib import Path
import subprocess
root = Path(__file__).resolve().parents[2]
# Reuse TL/entity/native-text owners from the working deleted-text transport suite.
fixture = (root/'tests/ghost_reply/host_flow.py').read_text().split("put('org/telegram/messenger/Test.java'")[0]
exec(fixture.replace('root=Path(__file__).resolve().parents[2]', 'root=Path(__file__).resolve().parents[2]'))
m = 'org/telegram/messenger/'
for name in ['JgDeletedMediaReply', 'JgMediaReplyFiles', 'JgMediaReplyLink']:
 put(m+name+'.java', (root/('TMessagesProj/src/main/java/'+m+name+'.java')).read_text())
p=d/'org/telegram/tgnet/TLRPC.java';s=p.read_text();s=s.replace('public static class MessageMedia{}','''public static class MessageMedia {public int ttl_seconds;public Photo photo;public Document document;}
 public static class FileLocation{public long volume_id;public int local_id;}
 public static class TL_fileLocationToBeDeprecated extends FileLocation{}
 public static class PhotoSize{public int w,h,size;public String type;public FileLocation location;}
 public static class TL_photoSize extends PhotoSize{}
 public static class Photo{public byte[] file_reference;public ArrayList<PhotoSize> sizes=new ArrayList<>();}
 public static class TL_photo extends Photo{}
 public static class Document{public long id,access_hash,size;public byte[] file_reference;public String mime_type;public int flags;public ArrayList<PhotoSize> thumbs=new ArrayList<>(),video_thumbs=new ArrayList<>();public ArrayList<String> attributes=new ArrayList<>();}
 public static class TL_document extends Document{}
 public static class TL_messages_sendMedia extends TLObject{public int flags;public InputReplyTo reply_to;}
''');s=s.replace('public long dialog_id;','public long dialog_id,random_id;public String attachPath;');p.write_text(s)
p=d/(m+'Owners.java');s=p.read_text();s=s.replace('int currentAccount;','int currentAccount;int jgMediaGroupCount;boolean attachPathExists,mediaExists;');s=s.replace('void applyNewText(){}','''void applyNewText(){}static boolean isVideoDocument(TLRPC.Document d){return d.attributes.contains("video")||d.attributes.contains("round");}static boolean isRoundVideoDocument(TLRPC.Document d){return d.attributes.contains("round");}static boolean isVoiceDocument(TLRPC.Document d){return d.attributes.contains("voice");}static boolean isGifDocument(TLRPC.Document d){return d.attributes.contains("gif");}''');s=s.replace('void putMessages(ArrayList','org.telegram.SQLite.SQLiteDatabase getDatabase(){return new org.telegram.SQLite.SQLiteDatabase();}void putMessages(ArrayList');s=s.replace('class SendMessagesHelper{','class SendMessagesHelper{static long random=1000;');s=s.replace('void sendMessage(SendMessageParams p){sent.add(p);}','''void sendMessage(SendMessageParams p){sent.add(p);if(p.jgMediaReplyPrepared!=null){var msg=new TLRPC.TL_message();msg.id=-1;msg.dialog_id=p.peer;msg.random_id=++random;msg.params=p.params;p.jgMediaReplyPrepared.run(new MessageObject(0,msg,false,false));}}''');s=s.replace('static class SendMessageParams{','''static class SendMessageParams{TLRPC.TL_photo photo;TLRPC.TL_document document;String path;Utilities.Callback<MessageObject> jgMediaReplyPrepared;
static SendMessageParams of(TLRPC.TL_photo photo,String path,long peer,MessageObject reply,MessageObject top,String caption,ArrayList<TLRPC.MessageEntity> ents,Object markup,HashMap<String,String> params,boolean notify,int date,int repeat,int ttl,Object parent,boolean spoiler){var p=of(caption,peer,reply,top,null,false,ents,markup,params,notify,date,repeat,null,false);p.photo=photo;p.path=path;return p;}
static SendMessageParams of(TLRPC.TL_document doc,Object edit,String path,long peer,MessageObject reply,MessageObject top,String caption,ArrayList<TLRPC.MessageEntity> ents,Object markup,HashMap<String,String> params,boolean notify,int date,int repeat,int ttl,Object parent,Object animation,boolean spoiler){var p=of(caption,peer,reply,top,null,false,ents,markup,params,notify,date,repeat,null,false);p.document=doc;p.path=path;return p;}
''');s=s.replace('int getMaxMessageLength()', 'int getCaptionMaxLengthLimit(){return 1024;}int getMaxMessageLength()');s=s.replace('static int NO_WRAP','static int NO_WRAP')
# Add the new localized resource constants to the reused owner fixture.
pos=s.index('class R');s=s[:pos]+s[pos:].replace('class string{','class string{static int JgDeletedReplyPhoto=20,JgDeletedReplyVideo=21,JgDeletedReplyRound=22,JgDeletedReplyVoice=23,JgDeletedReplyGif=24,JgDeletedReplyFile=25,JgDeletedReplyMediaUnavailable=26,JgDeletedReplyMediaSchedule=27;',1)
p.write_text(s)
p=d/'android/util/Base64.java';s=p.read_text().replace('NO_WRAP=2','NO_WRAP=2,DEFAULT=0');p.write_text(s)
put('android/graphics/BitmapFactory.java','package android.graphics;public class BitmapFactory{public static class Options{public boolean inJustDecodeBounds;public int outWidth,outHeight;}public static void decodeByteArray(byte[] b,int a,int c,Options o){}}')
put('org/telegram/SQLite/SQLiteCursor.java','package org.telegram.SQLite;public class SQLiteCursor{public boolean next(){return SQLiteDatabase.id>0;}public int intValue(int i){return SQLiteDatabase.id;}public void dispose(){}}')
put('org/telegram/SQLite/SQLiteDatabase.java','package org.telegram.SQLite;public class SQLiteDatabase{public static int id;public SQLiteCursor queryFinalized(String s){return new SQLiteCursor();}}')
put(m+'MediaOwners.java','''package org.telegram.messenger;import java.io.*;import java.util.*;import org.telegram.tgnet.*;
class Utilities{static Random random=new Random(44);interface Callback<T>{void run(T t);}}
class FileLoader{File getPathToAttach(TLRPC.FileLocation l,boolean cache){return new File(directory,"stock-photo.jpg");}static int MEDIA_DIR_CACHE=4;static File directory;static File getDirectory(int type){return directory;}static FileLoader getInstance(int a){return new FileLoader();}File getPathToAttach(TLRPC.PhotoSize s){return new File(directory, "canonical_"+s.w+".jpg");}}
class JgDeletedMessagesStore{static class DeletedMessage{long senderId,dialogId;int messageId;boolean contentNeverLoaded;byte[] raw;String mediaPath,localPath,thumbB64;}static ArrayList<DeletedMessage> rows=new ArrayList<>();static long generation=1;static JgDeletedMessagesStore getInstance(int a){return new JgDeletedMessagesStore();}MessagesStorage.Queue getQueue(){return new MessagesStorage.Queue();}long getMediaGeneration(){return generation;}ArrayList<DeletedMessage> getMediaReplyMessages(long did,int id){return new ArrayList<>(rows);}}
class JgGhostMedia{static HashMap<Integer,TLRPC.Message> originals=new HashMap<>();static TLRPC.Message deserialize(int a,byte[] raw){return originals.get((int)raw[0]);}}
class JgGhostPhoto{static class Result{File file;int width,height;}static Result find(int a,TLRPC.Message msg,String media,String local){var r=new Result();r.file=media==null?null:new File(media);r.width=1182;r.height=2560;return r;}}
class JgGhostDocument{static File find(int a,TLRPC.Message m,String media,String local){return media==null?null:new File(media);}}
class JgDeletedMediaDownload{static int requests;static TLRPC.PhotoSize largest(TLRPC.Message m){return m.media.photo.sizes.get(0);}static void requestForReply(int a,JgDeletedMessagesStore.DeletedMessage s){requests++;}}
''')
put(m+'TestMedia.java','''package org.telegram.messenger;import java.io.*;import java.nio.file.*;import java.util.*;import org.telegram.tgnet.*;
public class TestMedia{
static void check(boolean b){if(!b)throw new AssertionError();}static File original;
static MessageObject add(int id,String type){var msg=new TLRPC.TL_message();msg.id=id;msg.dialog_id=77;msg.message="caption😀";msg.media=new TLRPC.MessageMedia();if(type.equals("photo")){msg.media.photo=new TLRPC.TL_photo();var size=new TLRPC.TL_photoSize();size.w=1182;size.h=2560;msg.media.photo.sizes.add(size);}else{var doc=new TLRPC.TL_document();doc.id=99;doc.access_hash=999;doc.file_reference=new byte[]{4};doc.size=original.length();doc.mime_type=type.equals("voice")?"audio/ogg":"video/mp4";doc.attributes.add(type);msg.media.document=doc;}JgGhostMedia.originals.put(id,msg);var row=new JgDeletedMessagesStore.DeletedMessage();row.messageId=id;row.dialogId=77;row.senderId=77;row.raw=new byte[]{(byte)id};row.mediaPath=original.toString();JgDeletedMessagesStore.rows.add(row);var object=new MessageObject(0,msg,false,false);object.jgDeleted=true;return object;}
static JgDeletedMediaReply.Plan plan(MessageObject object){JgDeletedMediaReply.Plan[] result={null};JgDeletedMediaReply.prepare(0,object,(p,e)->result[0]=p);return result[0];}
static SendMessagesHelper.SendMessageParams answer(){var p=SendMessagesHelper.SendMessageParams.of("answer😀",77,null,null,null,false,new ArrayList<>(),null,null,true,0,0,null,false);p.payStars=3;return p;}
static void reset(){JgDeletedMessagesStore.rows.clear();JgGhostMedia.originals.clear();SendMessagesHelper.sent.clear();}
static MessageObject textPending(SendMessagesHelper.SendMessageParams p){var m=new TLRPC.TL_message();m.id=-2;m.dialog_id=77;m.message=p.message;m.entities=p.entities;m.params=new HashMap<>(p.params);return new MessageObject(0,m,false,false);}
public static void main(String[]args)throws Exception{JgGhostMode.bots[0]=args.length>0;
FileLoader.directory=Files.createTempDirectory("media-reply").toFile();original=new File(FileLoader.directory,"retained.jpg");byte[] bytes=new byte[136559];new Random(8).nextBytes(bytes);Files.write(original.toPath(),bytes);
var u=new TLRPC.User();u.id=77;u.access_hash=44;u.name="Александр";MessagesController.getInstance(0).users.put(77L,u);
// Real production byte copier: exact bytes, retained source survives; empty/missing originals leave no partial upload.
File copy=new File(FileLoader.directory,"copy");JgMediaReplyFiles.copy(original,copy);check(Arrays.equals(bytes,Files.readAllBytes(copy.toPath()))&&original.exists());
File failed=new File(FileLoader.directory,"failed");try{JgMediaReplyFiles.copy(new File(FileLoader.directory,"missing"),failed);throw new AssertionError();}catch(FileNotFoundException expected){}check(!failed.exists()&&!new File(failed+".part").exists());
var source=add(1,"photo");var p=plan(source);check(p!=null&&p.messageCount("answer",false)==1);check(p.send(answer()));check(!p.send(answer()));var upload=SendMessagesHelper.sent.get(0);check(upload.photo!=null&&upload.document==null&&upload.replyToMsg==null&&upload.payStars==3);check(upload.photo.sizes.get(0).w==1182&&upload.photo.sizes.get(0).h==2560);check(Arrays.equals(bytes,Files.readAllBytes(Path.of(upload.path)))&&original.exists());check(upload.message.contains("caption😀")&&upload.message.contains("answer😀"));Files.delete(Path.of(upload.path));
// Mixed native album: full members, native final-group marker, original ID order, one whole caption.
reset();source=add(2,"photo");add(3,"video");source.jgMediaGroupCount=2;p=plan(source);check(p!=null&&p.messageCount("answer",false)==2);check(p.send(answer()));var first=SendMessagesHelper.sent.get(0);var second=SendMessagesHelper.sent.get(1);check(first.photo!=null&&second.document!=null&&second.document.attributes.contains("video"));check(first.params.get("groupId").equals(second.params.get("groupId"))&&second.params.containsKey("final")&&second.message.isEmpty());check(second.document.id==0&&second.document.access_hash==0);for(var out:SendMessagesHelper.sent){check(Arrays.equals(bytes,Files.readAllBytes(Path.of(out.path))));Files.delete(Path.of(out.path));}
reset();source=add(4,"photo");source.jgMediaGroupCount=2;check(plan(source)==null&&SendMessagesHelper.sent.isEmpty());
// Missing full original never substitutes a thumbnail or clears the answer; explicit native download requested.
reset();source=add(5,"photo");JgDeletedMessagesStore.rows.get(0).mediaPath=null;check(plan(source)==null&&JgDeletedMediaDownload.requests==1&&SendMessagesHelper.sent.isEmpty());
for(String type:new String[]{"voice","gif","video","round"}){
 reset();source=add(6,type);p=plan(source);check(p!=null);check(p.canSchedule("answer",false)!=type.equals("round"));check(p.messageCount("answer",false)==(type.equals("round")?2:1));check(p.send(answer()));var media=SendMessagesHelper.sent.get(0);check(media.document.attributes.contains(type)&&Arrays.equals(bytes,Files.readAllBytes(Path.of(media.path))));
 if(type.equals("round")){
  check(media.message.isEmpty()&&SendMessagesHelper.sent.size()==2);var text=textPending(SendMessagesHelper.sent.get(1));var req=new TLRPC.TL_messages_sendMessage();req.message=text.messageOwner.message;int[] resumed={0},errors={0};check(JgMediaReplyLink.prepareRequest(0,req,text,()->resumed[0]++,()->errors[0]++));check(resumed[0]==0&&req.reply_to==null);
  var pending=new TLRPC.TL_message();pending.dialog_id=77;pending.random_id=Long.parseLong(text.messageOwner.params.get(JgMediaReplyLink.PARENT));pending.params=media.params;var canonical=new TLRPC.TL_message();canonical.id=501;canonical.dialog_id=77;
  JgMediaReplyLink.onMediaSent(1,new MessageObject(1,pending,false,false),canonical);check(resumed[0]==0);
  JgMediaReplyLink.onMediaSent(0,new MessageObject(0,pending,false,false),canonical);check(resumed[0]==1&&errors[0]==0&&((TLRPC.TL_inputReplyToMessage)req.reply_to).reply_to_msg_id==501);check(text.messageOwner.reply_to.reply_to_msg_id==501&&!text.messageOwner.params.containsKey(JgMediaReplyLink.PARENT));
 }
 Files.delete(Path.of(media.path));
}
// Restart: durable native metadata resolves only a positive server ID from stock account SQLite.
var params=answer();params.params=new HashMap<>();params.params.put(JgMediaReplyLink.PARENT,"9999");params.params.put(JgMediaReplyLink.SESSION,"100");var pending=textPending(params);var request=new TLRPC.TL_messages_sendMedia();org.telegram.SQLite.SQLiteDatabase.id=700;int[] resumed={0};JgMediaReplyLink.prepareRequest(0,request,pending,()->resumed[0]++,()->{throw new AssertionError();});check(resumed[0]==1&&((TLRPC.TL_inputReplyToMessage)request.reply_to).reply_to_msg_id==700);
// Native failure/cancel/logout close waits immediately, and a retry keeps its native durable metadata.
org.telegram.SQLite.SQLiteDatabase.id=0;
params.params.put(JgMediaReplyLink.PARENT,"12345");params.params.put(JgMediaReplyLink.SESSION,"100");pending=textPending(params);var wire=new TLRPC.TL_messages_sendMessage();int[] failures={0};JgMediaReplyLink.prepareRequest(0,wire,pending,()->{throw new AssertionError();},()->failures[0]++);
var badMedia=new TLRPC.TL_message();badMedia.dialog_id=77;badMedia.random_id=12345;badMedia.params=new HashMap<>();badMedia.params.put("jg_media_reply_anchor_v1","100");JgMediaReplyLink.onMediaFailed(0,badMedia);check(failures[0]==1&&pending.messageOwner.params.containsKey(JgMediaReplyLink.PARENT));
params.params.put(JgMediaReplyLink.PARENT,"12346");pending=textPending(params);JgMediaReplyLink.prepareRequest(0,new TLRPC.TL_messages_sendMessage(),pending,()->{throw new AssertionError();},()->failures[0]++);JgMediaReplyLink.cancel(0,pending);check(AndroidUtilities.timers.isEmpty()&&failures[0]==1);
params.params.put(JgMediaReplyLink.PARENT,"12347");pending=textPending(params);JgMediaReplyLink.prepareRequest(0,new TLRPC.TL_messages_sendMessage(),pending,()->{throw new AssertionError();},()->failures[0]++);JgMediaReplyLink.cleanup(0);check(AndroidUtilities.timers.isEmpty());
// Bounded concurrent waits and timeout: no silent send of an unlinked answer.
for(int n=0;n<17;n++){params.params.put(JgMediaReplyLink.PARENT,Long.toString(20000+n));pending=textPending(params);JgMediaReplyLink.prepareRequest(0,new TLRPC.TL_messages_sendMessage(),pending,()->{throw new AssertionError();},()->failures[0]++);}check(failures[0]==2&&AndroidUtilities.timers.size()==16);AndroidUtilities.timeout();check(failures[0]==18&&AndroidUtilities.timers.isEmpty());
// Explicit cancellation deletes only account-owned staged payload, protecting archive and other accounts.
var stageDir=new File(FileLoader.directory,"jg_reply_a0");stageDir.mkdirs();var cancelFile=new File(stageDir,"cancel.mp4");JgMediaReplyFiles.copy(original,cancelFile);
var canceled=new TLRPC.TL_message();canceled.params=new HashMap<>();canceled.params.put("jg_media_reply_anchor_v1","100");canceled.attachPath=cancelFile.toString();var cancelObject=new MessageObject(0,canceled,false,false);JgDeletedMediaReply.cancelUpload(1,cancelObject);check(cancelFile.exists());JgDeletedMediaReply.cancelUpload(0,cancelObject);check(!cancelFile.exists()&&original.exists());canceled.attachPath=original.toString();JgDeletedMediaReply.cancelUpload(0,cancelObject);check(original.exists());
// Prepared staging is discarded on stale account/archive state, without touching the retained source.
reset();source=add(7,"photo");p=plan(source);check(p!=null);JgDeletedMessagesStore.generation++;check(!p.matches(0,source)&&!p.send(answer()));JgDeletedMediaReply.discard(p);check(original.exists());
System.out.println("PASS production media reply: exact copy, native photo/grid/types, whole album, missing originals, round ACK and restart, account/stale guards");
}}
''')
# Execute the actual native photo acknowledgement branch with different server dimensions.
stock=(root/'TMessagesProj/src/main/java/org/telegram/messenger/SendMessagesHelper.java').read_text()
def block(start):
 a=stock.index(start);b=stock.index('{',a);i=b+1;depth=1
 while depth:
  depth+=(stock[i]=='{')-(stock[i]=='}');i+=1
 return stock[a:i]
path_method=block('private String jgOriginalPhotoPath(MessageObject') + '\n' + block('private String jgOriginalPhotoPath(HashMap')
start=stock.index('newMsg.media.photo = photo;', stock.index('public void sendMessage(SendMessageParams'))
a=stock.index('if (path != null && path.length() > 0 && path.startsWith("http"))', start)
b=stock.index('if (caption != null)', a)
photo_init=stock[a:b]
photo_ack=block('if (newMsg.params != null && "1".equals(newMsg.params.get("jg_original_photo_v1")))')
put(m+'TestPhotoAck.java','''package org.telegram.messenger;import java.io.*;import java.nio.file.*;import java.util.*;import org.telegram.tgnet.*;public class TestPhotoAck{int currentAccount=0;'''+path_method+'''
String init(TLRPC.TL_photo photo,String path,HashMap<String,String> params){var newMsg=new TLRPC.TL_message();'''+photo_init+'''return newMsg.attachPath;}
void ack(MessageObject newMsgObj,TLRPC.Message sentMessage){var newMsg=newMsgObj.messageOwner;var newMedia=newMsg.media;var sentMedia=sentMessage.media;'''+photo_ack+'''}
public static void main(String[]args)throws Exception{FileLoader.directory=Files.createTempDirectory("photo-ack").toFile();var retained=new File(FileLoader.directory,"retained.jpg");byte[] bytes=new byte[136559];new Random(5).nextBytes(bytes);Files.write(retained.toPath(),bytes);var dir=new File(FileLoader.directory,"jg_reply_a0");dir.mkdirs();var staged=new File(dir,"-11_0.jpg");JgMediaReplyFiles.copy(retained,staged);
var out=new TLRPC.TL_message();out.attachPath=staged.toString();out.params=new HashMap<>();out.params.put("jg_original_photo_v1","1");out.media=new TLRPC.MessageMedia();out.media.photo=new TLRPC.TL_photo();var prior=new TLRPC.TL_photoSize();prior.w=1182;prior.h=2560;out.media.photo.sizes.add(prior);var object=new MessageObject(0,out,false,false);
var canonical=new TLRPC.TL_message();canonical.media=new TLRPC.MessageMedia();canonical.media.photo=new TLRPC.TL_photo();var remote=new TLRPC.TL_photoSize();remote.w=591;remote.h=1280;canonical.media.photo.sizes.add(remote);
// Execute production NEW photo initialization before upload/ACK: local staged path must survive.
var sender=new TestPhotoAck();var localSize=new TLRPC.TL_photoSize();localSize.w=1182;localSize.h=2560;localSize.location=new TLRPC.TL_fileLocationToBeDeprecated();localSize.location.volume_id=-11;out.media.photo.sizes.clear();out.media.photo.sizes.add(localSize);
String selected=sender.init((TLRPC.TL_photo)out.media.photo,staged.toString(),out.params);
if(!selected.equals(staged.toString())||!new File(selected).isFile())throw new AssertionError("new native photo row discarded verified staged path: "+selected);
var ordinary=new HashMap<String,String>();String stockSelection=sender.init((TLRPC.TL_photo)out.media.photo,staged.toString(),ordinary);if(stockSelection.equals(staged.toString()))throw new AssertionError("stock send changed");
if(!sender.init((TLRPC.TL_photo)out.media.photo,"/outside/photo.jpg",out.params).equals(stockSelection))throw new AssertionError("outside staging accepted");
new TestPhotoAck().ack(object,canonical);var file=FileLoader.getInstance(0).getPathToAttach(remote);if(!retained.exists()||staged.exists()||!object.mediaExists||!Arrays.equals(bytes,Files.readAllBytes(file.toPath()))||out.media.photo.sizes!=canonical.media.photo.sizes)throw new AssertionError();
var stockPath="/stock/photo.jpg";out.params.clear();if(!new TestPhotoAck().jgOriginalPhotoPath(object,stockPath).equals(stockPath))throw new AssertionError();
System.out.println("PASS actual native photo ACK: 1182x2560 full bytes survive 591x1280 server metadata; retained source intact, regular path unchanged");}}
''')
files=[str(p) for p in d.rglob('*.java')]
subprocess.run(['javac','-encoding','UTF-8','-d',str(d),*files],check=True)
subprocess.run(['java','-cp',str(d),'org.telegram.messenger.TestMedia'],check=True)
subprocess.run(['java','-cp',str(d),'org.telegram.messenger.TestMedia','bot'],check=True)
subprocess.run(['java','-cp',str(d),'org.telegram.messenger.TestPhotoAck'],check=True)
# Check native file ownership boundaries exercised by the helper against the production stock uploader.
stock=(root/'TMessagesProj/src/main/java/org/telegram/messenger/SendMessagesHelper.java').read_text()
assert 'jgOriginalPhotoPath(message.obj,' in stock and 'jgOriginalPhotoPath(messageObject,' in stock
assert 'String stagedPath = jgOriginalPhotoPath(newMsgObj, "");' in stock and 'newMedia.photo.sizes = sentMedia.photo.sizes;' in stock
assert 'inputSingleMedia' not in (root/'TMessagesProj/src/main/java/org/telegram/messenger/JgDeletedMediaReply.java').read_text()  # native grouping owns uploadMedia negotiation
assert 'JgMediaReplyLink.cancel(currentAccount, object)' in stock and 'JgMediaReplyLink.cleanup(currentAccount)' in stock
assert stock.count('JgMediaReplyLink.onMediaSent(')==2
ui=(root/'TMessagesProj/src/main/java/org/telegram/ui/Components/ChatActivityEnterView.java').read_text()
assert ui.index('JgDeletedMediaReply.prepare(account, source,') < ui.index('final boolean allowConfirmFinal =',ui.index('protected boolean sendMessageInternal('))
assert 'answer.equals(messageEditText.getText().toString())' in ui and 'ticket != jgMediaReplyTicket' in ui
print('PASS native single/album staging upload, acknowledgement/error/cancel/logout owners and pre-clear composer guards')
