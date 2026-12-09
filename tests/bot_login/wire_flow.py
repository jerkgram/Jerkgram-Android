"""Production bot-auth request and real Telegram authorization roundtrip, no live token/network."""
from pathlib import Path
import subprocess, tempfile
root=Path(__file__).resolve().parents[2]
src=root/'TMessagesProj/src/main/java'
compiled=root/'TMessagesProj/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes'
w=Path(tempfile.mkdtemp(prefix='jg-bot-auth-'))
def put(name,text):
    p=w/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(text)
for name in ['SerializedData','InputSerializedData','OutputSerializedData','AbstractSerializedData','TLDataSourceType']:
    put('org/telegram/tgnet/'+name+'.java',(src/('org/telegram/tgnet/'+name+'.java')).read_text())
put('org/telegram/tgnet/tl/JgBotAuthorization.java',(src/'org/telegram/tgnet/tl/JgBotAuthorization.java').read_text())
# Only native allocation/logging scaffolding is replaced. TLRPC authorization/user are actual project classes.
flags=''.join('public static final int FLAG_%d=1<<%d;'%(i,i) for i in range(32))
put('org/telegram/tgnet/TLObject.java','''package org.telegram.tgnet;public class TLObject {'''+flags+'''
public static boolean hasFlag(int a,int b){return(a&b)!=0;}public static int setFlag(int a,int b,boolean v){return v?a|b:a&~b;}
public TLObject deserializeResponse(InputSerializedData s,int c,boolean e){return null;}
public void serializeToStream(OutputSerializedData s){}public void readParams(InputSerializedData s,boolean e){}
protected static <T extends TLObject>T TLdeserialize(Class<T> c,T o,InputSerializedData s,int code,boolean e){if(o==null)throw new AssertionError(code);o.readParams(s,e);return o;}}
''')
put('org/telegram/messenger/BuildVars.java','package org.telegram.messenger;public class BuildVars {public static boolean LOGS_ENABLED=true;}')
put('org/telegram/messenger/FileLog.java','package org.telegram.messenger;public class FileLog {public static void e(Object o){throw new AssertionError(o);}}')
put('Test.java','''import org.telegram.tgnet.*;import org.telegram.tgnet.tl.JgBotAuthorization;
public class Test {static void check(boolean v){if(!v)throw new AssertionError();}
public static void main(String[] args){JgBotAuthorization req=new JgBotAuthorization();req.apiId=12345;req.apiHash="synthetic_hash";req.token="123456:synthetic_token";
SerializedData out=new SerializedData();req.serializeToStream(out);SerializedData wire=new SerializedData(out.toByteArray());
check(wire.readInt32(true)==0x67a3ff2c);check(wire.readInt32(true)==0);check(wire.readInt32(true)==12345);
check(wire.readString(true).equals("synthetic_hash"));check(wire.readString(true).equals("123456:synthetic_token"));
TLRPC.TL_auth_authorization auth=new TLRPC.TL_auth_authorization();TLRPC.TL_user bot=new TLRPC.TL_user();bot.id=123456;bot.bot=true;bot.bot_info_version=1;auth.user=bot;
SerializedData response=new SerializedData();auth.serializeToStream(response);SerializedData in=new SerializedData(response.toByteArray());
TLRPC.TL_auth_authorization result=(TLRPC.TL_auth_authorization)req.deserializeResponse(in,in.readInt32(true),true);
check(result.user.bot&&result.user.id==123456);
System.out.println("PASS: bot auth constructor/flags/API fields/token wire order; real Telegram bot authorization/user roundtrip");}}
''')
subprocess.run(['javac','-cp',str(compiled),'-d',str(w/'classes')]+[str(p) for p in w.rglob('*.java')],check=True)
subprocess.run(['java','-cp',str(w/'classes')+':'+str(compiled),'Test'],check=True)
