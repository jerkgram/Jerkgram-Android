from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[2]
with tempfile.TemporaryDirectory() as tmp:
 d=Path(tmp)
 src=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgProtectedContent.java').read_text()
 # Compile the actual forwarding policy with minimal owners; keep its expressions unchanged.
 start=src.index('    public static boolean localForward(')
 end=src.index('    public static boolean allow(',start)
 policy=src[start:end]
 files={
 'org/telegram/tgnet/TLRPC.java':'package org.telegram.tgnet;public class TLRPC {public static class Message {public Media media=new Media();}public static class TL_message_secret extends Message {}public static class Media {public Object document,photo;}}',
 'org/telegram/messenger/Test.java':'''package org.telegram.messenger;
import org.telegram.tgnet.TLRPC;
class MessageObject {boolean jgRetainedView,jgDeleted;int currentAccount; TLRPC.Message messageOwner=new TLRPC.Message();}
class JgSettingsStore {static class Keys {static final String PROTECTED_FORWARD="forward";}}
class JgLocalSpeech {static final String ACCESS="speech";static boolean available(MessageObject o){return false;}}
class JgProtectedContent {
 static boolean[] enabled={true,false},retention={true,true};static boolean protectedFlag,ttl;
 static boolean enabled(int a,String k){return enabled[a];}static boolean enabled(MessageObject o,String k){return enabled[o.currentAccount];}static boolean retain(int a){return retention[a];}
 static boolean protectedMessage(MessageObject o){return protectedFlag;}static boolean ephemeral(TLRPC.Message m){return ttl;}
'''+policy+'''}
public class Test {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] a){
 MessageObject m=new MessageObject();m.messageOwner.media.document=new Object();
 check(!JgProtectedContent.localForward(m));JgProtectedContent.ttl=true;
 check(JgProtectedContent.localForward(m));
 m.currentAccount=1;check(!JgProtectedContent.localForward(m));m.currentAccount=0;
 JgProtectedContent.retention[0]=false;check(!JgProtectedContent.localForward(m));JgProtectedContent.retention[0]=true;
 m.messageOwner.media.document=null;check(!JgProtectedContent.localForward(m));
 m.messageOwner.media.photo=new Object();check(JgProtectedContent.localForward(m));
 m.messageOwner=new TLRPC.TL_message_secret();m.messageOwner.media.document=new Object();check(JgProtectedContent.localForward(m));
 m.currentAccount=1;check(!JgProtectedContent.localForward(m));m.currentAccount=0;
 m.messageOwner=new TLRPC.Message();JgProtectedContent.ttl=false;JgProtectedContent.protectedFlag=true;check(JgProtectedContent.localForward(m));
 JgProtectedContent.protectedFlag=false;m.jgRetainedView=true;check(JgProtectedContent.localForward(m));m.currentAccount=1;check(!JgProtectedContent.localForward(m));
 check(!JgProtectedContent.localForward(null));System.out.println("PASS production local-forward policy: TTL voice/photo, empty expired media, account isolation, retention OFF, secret chats and protected ordinary messages");
 m.jgRetainedView=false;m.jgDeleted=true;check(JgProtectedContent.localForward(m));
 check(JgProtectedContent.canAcquire(m,"forward"));check(!JgProtectedContent.canAcquire(m,"save"));
 JgProtectedContent.protectedFlag=true;check(!JgProtectedContent.canAcquire(m,"forward"));
 JgProtectedContent.protectedFlag=false;JgProtectedContent.ttl=true;check(!JgProtectedContent.canAcquire(m,"forward"));
 JgProtectedContent.ttl=false;m.jgDeleted=false;check(JgProtectedContent.canAcquire(m,"forward"));
 System.out.println("PASS deleted ID intercepted with bypass OFF; ordinary/mixed copy allowed; protected and TTL permissions preserved");
 }}'''}
 for name,s in files.items():
  p=d/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(s)
 subprocess.run(['javac','-d',str(d)]+[str(p) for p in d.rglob('*.java')],check=True)
 subprocess.run(['java','-cp',str(d),'org.telegram.messenger.Test'],check=True)
