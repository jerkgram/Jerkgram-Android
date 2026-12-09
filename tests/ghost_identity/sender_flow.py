"""Actual compiled Telegram TL_message wire format + production snapshot/repair code.
Requires the checkout's compiled Android classes; native allocation/logging are JVM scaffolding.
"""
from pathlib import Path
import subprocess,tempfile
repo=Path(__file__).resolve().parents[2]
src=repo/'TMessagesProj/src/main/java'
compiled=repo/'TMessagesProj/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes'
assert (compiled/'org/telegram/tgnet/TLRPC$TL_message.class').exists(), 'Compile Telegram classes before this test'
d=Path(tempfile.mkdtemp(prefix='jg-sender-wire-'))
def put(name,s):
 p=d/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(s)
def block(s,marker):
 a=s.index(marker);i=s.index('{',a)+1;n=1
 while n:n+=(s[i]=='{')-(s[i]=='}');i+=1
 return s[a:i]
for name in ['SerializedData','InputSerializedData','OutputSerializedData','AbstractSerializedData','TLDataSourceType']:
 put('org/telegram/tgnet/'+name+'.java',(src/('org/telegram/tgnet/'+name+'.java')).read_text())
flags=''.join('public static final int FLAG_%d=1<<%d;'%(i,i) for i in range(32))
put('org/telegram/tgnet/TLObject.java','''package org.telegram.tgnet;public class TLObject {'''+flags+'''
public static boolean hasFlag(int a,int b){return(a&b)!=0;}public static int setFlag(int a,int b,boolean v){return v?a|b:a&~b;}
public void serializeToStream(OutputSerializedData s){}public void readParams(InputSerializedData s,boolean e){}
public int getObjectSize(){SerializedData s=new SerializedData(true);serializeToStream(s);return s.length();}
protected static <T extends TLObject>T TLdeserialize(Class<T> c,T o,InputSerializedData s,int code,boolean e){if(o==null)throw new AssertionError(code);o.readParams(s,e);return o;}}
''')
put('org/telegram/messenger/BuildVars.java','package org.telegram.messenger;public class BuildVars {public static boolean LOGS_ENABLED=true;}')
for name in ['FileLog','JgLog']:put('org/telegram/messenger/'+name+'.java','package org.telegram.messenger;public class '+name+' {public static void e(Object o){throw new AssertionError(o);}}')
put('org/telegram/messenger/ApplicationLoader.java','package org.telegram.messenger;public class ApplicationLoader {public static boolean isAndroidTestEnvironment(){return true;}}')
put('androidx/annotation/Nullable.java','package androidx.annotation;public @interface Nullable {}')
put('org/telegram/messenger/UserConfig.java','''package org.telegram.messenger;public class UserConfig {public static UserConfig[] users={new UserConfig(101),new UserConfig(202)};long id;UserConfig(long n){id=n;}public static UserConfig getInstance(int a){return users[a];}public long getClientUserId(){return id;}}''')
mo=(src/'org/telegram/messenger/MessageObject.java').read_text()
put('org/telegram/messenger/MessageObject.java','package org.telegram.messenger;import org.telegram.tgnet.TLRPC;public class MessageObject {'+block(mo,'    public static long getPeerId(TLRPC.Peer')+'}')
put('org/telegram/messenger/JgDeletedIdentity.java',(src/'org/telegram/messenger/JgDeletedIdentity.java').read_text())
store=(src/'org/telegram/messenger/JgDeletedMessagesStore.java').read_text()
put('org/telegram/messenger/JgDeletedMessagesStore.java','package org.telegram.messenger;import org.telegram.tgnet.*;public class JgDeletedMessagesStore {'+block(store,'    public static byte[] serializeMessage(')+'}')
put('Test.java','''import org.telegram.tgnet.*;import org.telegram.messenger.*;
public class Test {
static void check(boolean b){if(!b)throw new AssertionError();}
static TLRPC.TL_message own(long self){var m=new TLRPC.TL_message();m.id=39035;m.out=true;m.date=123;m.message="fixture";var p=new TLRPC.TL_peerChannel();p.channel_id=3000000001L;m.peer_id=p;var u=new TLRPC.TL_peerUser();u.user_id=self;m.from_id=u;return m;}
static TLRPC.Message read(byte[] raw){var s=new SerializedData(raw);return TLRPC.Message.TLdeserialize(s,s.readInt32(true),true);}
public static void main(String[] a){
var m=own(101);int original=m.flags;var old=new SerializedData();m.serializeToStream(old);var broken=read(old.toByteArray());check(MessageObject.getPeerId(broken.from_id)==-3000000001L); // Reproduce actual upstream fallback.
m.flags=original;var raw=JgDeletedMessagesStore.serializeMessage(m);var fixed=read(raw);check(fixed.from_id.user_id==101&&fixed.out&&m.flags==original&&m.from_id.user_id==101);check((fixed.flags&TLRPC.MESSAGE_FLAG_HAS_FROM_ID)!=0);
JgDeletedIdentity.restoreOutgoing(0,broken,true,101,-3000000001L);check(broken.from_id.user_id==101);var second=read(JgDeletedMessagesStore.serializeMessage(broken));check(second.from_id.user_id==101);
for(int kind=0;kind<3;kind++){var explicit=own(101);explicit.flags|=TLRPC.MESSAGE_FLAG_HAS_FROM_ID;explicit.from_id=kind==0?new TLRPC.TL_peerChannel():kind==1?new TLRPC.TL_peerChat():new TLRPC.TL_peerUser();if(kind==0)explicit.from_id.channel_id=3000000001L;else if(kind==1)explicit.from_id.chat_id=700;else explicit.from_id.user_id=909;
var p=explicit.from_id;JgDeletedIdentity.restoreOutgoing(0,explicit,true,101,-3000000001L);check(explicit.from_id==p);}
var other=read(old.toByteArray());JgDeletedIdentity.restoreOutgoing(1,other,true,101,-3000000001L);check(other.from_id.channel_id==3000000001L);JgDeletedIdentity.restoreOutgoing(0,other,false,101,-3000000001L);check(other.from_id.channel_id==3000000001L);
var accountB=read(old.toByteArray());JgDeletedIdentity.restoreOutgoing(1,accountB,true,202,-3000000001L);check(accountB.from_id.user_id==202);
var noEvidence=read(old.toByteArray());JgDeletedIdentity.restoreOutgoing(0,noEvidence,true,0,-3000000001L);check(noEvidence.from_id.channel_id==3000000001L);
System.out.println("PASS: real Telegram TL_message reproduces group-as-author bug; production snapshot flag fix + legacy repair preserve self across restart, explicit anonymous/send-as peers, and account isolation");}}
''')
subprocess.run(['javac','-cp',str(compiled),'-d',str(d/'classes')]+[str(p) for p in d.rglob('*.java')],check=True)
subprocess.run(['java','-cp',str(d/'classes')+':'+str(compiled),'Test'],check=True)
