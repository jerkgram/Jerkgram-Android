"""Execute production ASR routing/cache migration against account/source combinations."""
from pathlib import Path
import subprocess
import tempfile
root=Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgLocalSpeech.java').read_text()
methods=s[s.index('    public static boolean available('):s.index('    private static final class Job')]
code=r'''
class Message {boolean voiceTranscriptionFinal,voiceTranscriptionOpen,ttl;long voiceTranscriptionId;String voiceTranscription;}
class MessageObject {Message messageOwner=new Message();int currentAccount,id=5;long did=9;boolean jgDeleted,jgRetainedView,voice=true,round;int getId(){return id;}long getDialogId(){return did;}boolean isVoice(){return voice;}boolean isRoundVideo(){return round;}}
class UserConfig {static UserConfig[] users={new UserConfig(),new UserConfig()};boolean premium;static UserConfig getInstance(int a){return users[a];}boolean isPremium(){return premium;}}
class JgLocalPremium {static boolean enabled=true;static boolean transcribe(int a){return enabled;}}
class TranscribeButton {static boolean trial;static boolean canTranscribeTrial(MessageObject m){return trial;}}
class DialogObject {static boolean isEncryptedDialog(long d){return (d&(1L<<62))!=0;}}
class JgProtectedContent {static boolean ephemeral(Message m){return m.ttl;}}
public class Routing {
METHODS
static void check(boolean v){if(!v)throw new AssertionError();}
public static void main(String[] args){
 MessageObject m=new MessageObject();check(available(m)&&!preferServer(m));
 TranscribeButton.trial=true;check(preferServer(m)&&!available(m));
 m.jgDeleted=true;check(!preferServer(m));m.jgDeleted=false;
 TranscribeButton.trial=false;check(!preferServer(m)&&available(m));
 UserConfig.users[0].premium=true;check(!available(m)&&preferServer(m));
 m.currentAccount=1;check(available(m)&&!preferServer(m));m.currentAccount=0;
 m.jgDeleted=true;check(available(m)&&!preferServer(m));m.jgDeleted=false;
 m.jgRetainedView=true;check(available(m));m.jgRetainedView=false;
 m.did=(1L<<62)|9;m.id=-5;check(available(m));m.did=9;m.id=5;
 m.messageOwner.ttl=true;check(available(m));m.messageOwner.ttl=false;
 m.voice=false;m.round=true;check(preferServer(m));m.round=false;check(!preferServer(m)&&!available(m));m.voice=true;
 m.messageOwner.voiceTranscriptionFinal=true;m.messageOwner.voiceTranscriptionOpen=true;m.messageOwner.voiceTranscription="old local";
 check(clearLocalResultForServer(m));check(m.messageOwner.voiceTranscription==null&&!m.messageOwner.voiceTranscriptionFinal&&!m.messageOwner.voiceTranscriptionOpen);
 check(!clearLocalResultForServer(m));
 m.messageOwner.voiceTranscription="server";m.messageOwner.voiceTranscriptionFinal=true;m.messageOwner.voiceTranscriptionId=123;
 check(!clearLocalResultForServer(m)&&"server".equals(m.messageOwner.voiceTranscription));
 m.messageOwner.voiceTranscriptionId=0;m.jgDeleted=true;check(!clearLocalResultForServer(m));
 JgLocalPremium.enabled=false;check(!available(m));m.jgDeleted=false;check(preferServer(m));
 check(!available(null)&&!preferServer(null)&&!clearLocalResultForServer(null));
 System.out.println("PASS production ASR routing: real Premium vs local, account isolation, voice/round, secret/deleted/TTL exceptions, local-cache retry, server-cache preservation");
}}
'''.replace('METHODS',methods)
with tempfile.TemporaryDirectory() as d:
 p=Path(d)/'Routing.java';p.write_text(code)
 subprocess.run(['javac',str(p)],check=True)
 subprocess.run(['java','-cp',d,'Routing'],check=True)
