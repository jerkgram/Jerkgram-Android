"""Production custom-params codec, real host SQLite, and a second JVM for reload.
NativeByteBuffer is replaced by Telegram's Java SerializedData on this host.
This does not execute Android MessagesStorage, native SQLite or an Activity restart.
"""
from pathlib import Path
import subprocess, tempfile, sqlite3
ROOT=Path(__file__).resolve().parents[2]
JAVA=ROOT/'TMessagesProj/src/main/java/org/telegram'
with tempfile.TemporaryDirectory() as tmp:
    tmp=Path(tmp)
    def write(name, text):
        p=tmp/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(text)
    for name in ('InputSerializedData','OutputSerializedData','AbstractSerializedData','TLDataSourceType','SerializedData'):
        write('org/telegram/tgnet/'+name+'.java',(JAVA/('tgnet/'+name+'.java')).read_text())
    write('org/telegram/messenger/MessageCustomParamsHelper.java',(JAVA/'messenger/MessageCustomParamsHelper.java').read_text())
    write('org/telegram/messenger/BuildVars.java','package org.telegram.messenger; public class BuildVars {public static boolean LOGS_ENABLED=false;}')
    write('org/telegram/messenger/FileLog.java','package org.telegram.messenger; public class FileLog {public static void e(Object e){throw new AssertionError(e);}}')
    write('org/telegram/tgnet/NativeByteBuffer.java','''package org.telegram.tgnet;
public class NativeByteBuffer extends SerializedData {
 public NativeByteBuffer(int size){super(size);}public NativeByteBuffer(byte[] bytes){super(bytes);}public void reuse(){cleanup();}
}''')
    write('org/telegram/tgnet/TLObject.java','''package org.telegram.tgnet;
public class TLObject {
 public static final int FLAG_10=1<<10,FLAG_11=1<<11,FLAG_12=1<<12,FLAG_13=1<<13,FLAG_14=1<<14,FLAG_15=1<<15,FLAG_16=1<<16;
 public static int setFlag(int f,int b,boolean v){return v?f|b:f&~b;}public static boolean hasFlag(int f,int b){return (f&b)!=0;}
 public void serializeToStream(OutputSerializedData s){} public void readParams(InputSerializedData s,boolean e){}
 public int getObjectSize(){SerializedData s=new SerializedData(true);serializeToStream(s);return s.length();}
}''')
    write('org/telegram/tgnet/TLRPC.java','''package org.telegram.tgnet;
public class TLRPC {
 public static class Message {
  public TLObject action;
  public String voiceTranscription,originalLanguage,translatedToLanguage,translatedSummaryLanguage;
  public boolean voiceTranscriptionLocal,voiceTranscriptionOpen,voiceTranscriptionFinal,voiceTranscriptionForce,voiceTranscriptionRated,premiumEffectWasPlayed,summarizedOpen;
  public long voiceTranscriptionId,errorAllowedPriceStars,errorNewPriceStars;
  public int[] voiceTranscriptionWords;
  public TL_textWithEntities translatedText,translatedVoiceTranscription,summaryText,translatedSummaryText;
  public org.telegram.messenger.TranslateController.PollText translatedPoll;
  public org.telegram.tgnet.tl.TL_iv.RichMessage translatedRichMessage;
 }
 public static class TL_messageActionGramTransfer extends TLObject {public boolean comment_encrypted,comment_encrypted_preparing;}
 public static class TL_textWithEntities extends TLObject {
  public static TL_textWithEntities TLdeserialize(InputSerializedData s,int c,boolean e){throw new AssertionError("Unexpected text entities fixture");}
 }
}''')
    write('org/telegram/messenger/TranslateController.java','''package org.telegram.messenger;
import org.telegram.tgnet.*;
public class TranslateController {public static class PollText extends TLObject {
 public static PollText TLdeserialize(InputSerializedData s,int c,boolean e){throw new AssertionError("Unexpected poll fixture");}
}}''')
    write('org/telegram/tgnet/tl/TL_iv.java','''package org.telegram.tgnet.tl;
import org.telegram.tgnet.*;
public class TL_iv {public static class RichMessage extends TLObject {
 public static RichMessage TLdeserialize(InputSerializedData s,int c,boolean e){throw new AssertionError("Unexpected rich fixture");}
}}''')
    write('CodecTest.java','''import java.nio.file.*;import java.util.Arrays;
import org.telegram.tgnet.*;import org.telegram.messenger.MessageCustomParamsHelper;
public class CodecTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception {
  Path blob=Path.of(args[1]);TLRPC.Message message=new TLRPC.Message();
  if(args[0].equals("write")) {
   check(MessageCustomParamsHelper.writeLocalParams(message)==null);
   message.voiceTranscription="Привет! Local transcript 🗣";
   message.voiceTranscriptionLocal=true;message.voiceTranscriptionFinal=true;message.voiceTranscriptionOpen=true;
   message.voiceTranscriptionWords=new int[]{0,120,5,320};message.originalLanguage="ru";
   TLRPC.Message copy=new TLRPC.Message();MessageCustomParamsHelper.copyParams(message,copy);
   check(copy.voiceTranscriptionLocal&&Arrays.equals(copy.voiceTranscriptionWords,message.voiceTranscriptionWords));
   Files.write(blob,MessageCustomParamsHelper.writeLocalParams(message).toByteArray());
  } else {
   MessageCustomParamsHelper.readLocalParams(message,new NativeByteBuffer(Files.readAllBytes(blob)));
   check(message.voiceTranscription.equals("Привет! Local transcript 🗣"));
   check(message.voiceTranscriptionLocal&&message.voiceTranscriptionFinal&&message.voiceTranscriptionOpen);
   check(message.voiceTranscriptionId==0&&Arrays.equals(message.voiceTranscriptionWords,new int[]{0,120,5,320}));
   check("ru".equals(message.originalLanguage));
   message.voiceTranscriptionLocal=false;message.voiceTranscriptionWords=null;message.voiceTranscriptionId=123;
   TLRPC.Message old=new TLRPC.Message();MessageCustomParamsHelper.readLocalParams(old,new NativeByteBuffer(MessageCustomParamsHelper.writeLocalParams(message).toByteArray()));
   check(!old.voiceTranscriptionLocal&&old.voiceTranscriptionWords==null&&old.voiceTranscriptionId==123);
  }
 }
}''')
    subprocess.run(['javac','-d',str(tmp)]+[str(p) for p in tmp.rglob('*.java')],check=True)
    blob=tmp/'params.bin'
    subprocess.run(['java','-cp',str(tmp),'CodecTest','write',str(blob)],check=True)
    # Use the production UPDATE statement and account-local database files.
    storage=(JAVA/'messenger/MessagesStorage.java').read_text()
    sql='UPDATE messages_v2 SET custom_params = ? WHERE mid = ? AND uid = ?'
    assert sql in storage
    for account in ('A','B'):
        with sqlite3.connect(tmp/(account+'.db')) as db:
            db.execute('CREATE TABLE messages_v2(mid INTEGER,uid INTEGER,custom_params BLOB,PRIMARY KEY(mid,uid))')
            db.executemany('INSERT INTO messages_v2 VALUES(?,?,NULL)',[(5,10),(5,11)])
            if account=='A':db.execute(sql,(blob.read_bytes(),5,10))
    blob.unlink()
    with sqlite3.connect(tmp/'A.db') as db:
        blob.write_bytes(db.execute('SELECT custom_params FROM messages_v2 WHERE mid=5 AND uid=10').fetchone()[0])
        assert db.execute('SELECT custom_params FROM messages_v2 WHERE mid=5 AND uid=11').fetchone()[0] is None
    with sqlite3.connect(tmp/'B.db') as db:
        assert db.execute('SELECT custom_params FROM messages_v2 WHERE mid=5 AND uid=10').fetchone()[0] is None
    subprocess.run(['java','-cp',str(tmp),'CodecTest','read',str(blob)],check=True)
print('PASS production codec + host SQLite reopen + second JVM: local text/flags/word timings survive, dialog/account isolation, old cloud metadata remains compatible; Android lifecycle NOT VERIFIED')
