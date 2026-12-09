"""Run production transcription orchestration; mock acquisition/model/decoder, not their order."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
source = (root/'TMessagesProj/src/main/java/org/telegram/messenger/JgLocalSpeech.java').read_text()
method = source[source.index('    public static void transcribe('):source.index('    private static String decode(')]
code = r'''
import java.io.*;import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;
class Queue {ArrayDeque<Runnable> jobs=new ArrayDeque<>();void execute(Runnable r){jobs.add(r);}void postRunnable(Runnable r){jobs.add(r);}void drain(){while(!jobs.isEmpty())jobs.remove().run();}}
class AndroidUtilities {static Queue ui=new Queue();static void runOnUIThread(Runnable r){ui.execute(r);}}
class MessageObject {int currentAccount;org.telegram.tgnet.TLRPC.Message messageOwner=new org.telegram.tgnet.TLRPC.Message();long getDialogId(){return 55;}int getId(){return -8;}}
class UserConfig {static long user=9;static UserConfig getInstance(int a){return new UserConfig();}long getClientUserId(){return user;}}
class JgLocalPremium {static boolean enabled=true;static boolean transcribe(int a){return enabled;}}
class NotificationCenter {static int voiceTranscriptionUpdate;static NotificationCenter getInstance(int a){return new NotificationCenter();}void postNotificationName(int n,Object...a){}}
class TranscribeButton {static void openVideoTranscription(MessageObject m){}}
class MessagesStorage {static int writes;static MessagesStorage getInstance(int a){return new MessagesStorage();}void updateMessageVoiceTranscription(long d,int i,String t,Object m){if(d!=55||i!=-8)throw new AssertionError();writes++;}}
class R {static class string {static int JgSpeechBusy=1,JgSpeechDownloadFirst=2,JgSpeechFailed=3,JgSpeechModelFailed=4;}}
class FileLog {static void e(String s){}}
class JgProtectedResources {interface Done{void run(File f,int error);}static Done callback;static Queue QUEUE=new Queue();static void acquire(MessageObject m,String k,Done c){callback=c;}}
public class SpeechPipeline {
 static final String ACCESS="speech";static Queue worker=new Queue();static AtomicIntegerArray generations=new AtomicIntegerArray(4);
 static class Job {Job(MessageObject m){}}static Job pending;static boolean installing,cancelInstall,modelReady=true;static int models,decodes,errors;
 static boolean available(MessageObject m){return m!=null&&JgLocalPremium.enabled;}static boolean preferServer(MessageObject m){return false;}static String language(int a){return "ru";}static void error(int n){errors++;}
 static File modelDirectory(String l){return new File("unused");}
 static boolean prepareModel(String l,java.util.function.BooleanSupplier active){models++;return modelReady&&active.getAsBoolean();}
 static String decode(File f,File model,java.util.function.BooleanSupplier active){if(models!=1||!f.isFile())throw new AssertionError();decodes++;return "recognized";}
 METHOD
 static void check(boolean b){if(!b)throw new AssertionError();}
 static MessageObject reset(){pending=null;installing=false;worker=new Queue();AndroidUtilities.ui=new Queue();generations=new AtomicIntegerArray(4);JgProtectedResources.QUEUE=new Queue();models=decodes=errors=MessagesStorage.writes=0;modelReady=true;UserConfig.user=9;JgLocalPremium.enabled=true;return new MessageObject();}
 static File audio()throws Exception{File f=File.createTempFile("speech-test",".ogg");try(FileOutputStream out=new FileOutputStream(f)){out.write(1);}return f;}
 static void finish(File f){JgProtectedResources.callback.run(f,0);worker.drain();AndroidUtilities.ui.drain();JgProtectedResources.QUEUE.drain();}
 public static void main(String[] args)throws Exception{
  MessageObject m=reset();File f=audio();transcribe(m);check(pending!=null&&models==0&&decodes==0);finish(f);check(MessagesStorage.writes==1&&m.messageOwner.voiceTranscriptionFinal&&"recognized".equals(m.messageOwner.voiceTranscription)&&!f.exists());
  m=reset();transcribe(m);finish(null);check(MessagesStorage.writes==0&&models==0&&pending==null&&errors==1);
  m=reset();transcribe(m);f=audio();generations.incrementAndGet(0);finish(f);check(MessagesStorage.writes==0&&!f.exists());
  m=reset();transcribe(m);f=audio();JgProtectedResources.callback.run(f,0);worker.drain();UserConfig.user++;AndroidUtilities.ui.drain();check(MessagesStorage.writes==0&&!f.exists());
  m=reset();transcribe(m);f=audio();JgProtectedResources.callback.run(f,0);worker.drain();m.messageOwner=new org.telegram.tgnet.TLRPC.Message();AndroidUtilities.ui.drain();check(MessagesStorage.writes==0);
  m=reset();transcribe(m);modelReady=false;f=audio();finish(f);check(decodes==0&&errors==1&&!f.exists()&&pending==null);
  m=reset();transcribe(m);f=audio();JgLocalPremium.enabled=false;finish(f);check(models==0&&!f.exists());
  m=reset();transcribe(m);transcribe(new MessageObject());check(errors==1);finish(audio());check(MessagesStorage.writes==1);
  System.out.println("PASS production speech pipeline: acquisition → model → decode → native transcript, negative ID, failure, cancellation, logout, replaced owner, OFF, duplicate tap, staging cleanup");
 }
}
'''.replace('METHOD', method)
with tempfile.TemporaryDirectory() as td:
    p=Path(td)
    (p/'SpeechPipeline.java').write_text(code)
    t=p/'org/telegram/tgnet/TLRPC.java';t.parent.mkdir(parents=True)
    t.write_text('package org.telegram.tgnet;public class TLRPC {public static class Message {public String voiceTranscription;public long voiceTranscriptionId;public boolean voiceTranscriptionFinal,voiceTranscriptionOpen;}}')
    subprocess.run(['javac','-d',td,str(t),str(p/'SpeechPipeline.java')],check=True)
    subprocess.run(['java','-cp',td,'SpeechPipeline'],check=True)
