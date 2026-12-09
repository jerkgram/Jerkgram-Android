"""Run production importer conversion/validation with real TL serializers.
Android database and JSON holders are doubles; no claim of Android import integration.
"""
from pathlib import Path
import subprocess
root=Path(__file__).resolve().parents[2]
# Reuse the existing wire test's real serialization classes and native-allocation doubles.
setup=(root/'tests/bot_login/wire_flow.py').read_text().split("put('Test.java',",1)[0]
exec(compile(setup,str(root/'tests/bot_login/wire_flow.py'),'exec'))
p=w/'org/telegram/tgnet/TLObject.java'
p.write_text(p.read_text().replace('public void serializeToStream','public int getObjectSize(){SerializedData s=new SerializedData(true);serializeToStream(s);return s.length();}\npublic void serializeToStream'))
put('org/telegram/messenger/ApplicationLoader.java','package org.telegram.messenger;public class ApplicationLoader {public static boolean isAndroidTestEnvironment(){return false;}}')
put('android/text/TextUtils.java','package android.text;public class TextUtils {public static boolean isEmpty(CharSequence s){return s==null||s.length()==0;}}')
put('android/content/ContentValues.java','package android.content;public class ContentValues extends java.util.HashMap<String,Object> {}')
put('android/database/sqlite/SQLiteDatabase.java','''package android.database.sqlite;public class SQLiteDatabase {
public static int CONFLICT_IGNORE=4;public java.util.List<android.content.ContentValues> peers=new java.util.ArrayList<>();public Object[] metadata;
public long insertWithOnConflict(String t,String n,android.content.ContentValues v,int c){peers.add(v);return 1;}
public void execSQL(String q,Object[]args){metadata=args;}}''')
put('org/json/JSONObject.java','''package org.json;public class JSONObject extends java.util.HashMap<String,Object>{
public JSONObject put(String k,Object v){super.put(k,v);return this;}public boolean has(String k){return containsKey(k);}
public long getLong(String k){return ((Number)get(k)).longValue();}public int getInt(String k){return ((Number)get(k)).intValue();}
public String getString(String k){return (String)get(k);}public String optString(String k,String fallback){return (String)getOrDefault(k,fallback);}
public boolean optBoolean(String k,boolean f){return (Boolean)getOrDefault(k,f);}public JSONObject getJSONObject(String k){return (JSONObject)get(k);}
public JSONObject optJSONObject(String k){return (JSONObject)get(k);}}''')
put('org/telegram/messenger/UserObject.java','package org.telegram.messenger;public class UserObject {public static String getUserName(org.telegram.tgnet.TLRPC.User u){return u.first_name+" "+u.last_name;}}')
put('org/telegram/messenger/ChatObject.java','package org.telegram.messenger;public class ChatObject {public static boolean isChannel(org.telegram.tgnet.TLRPC.Chat c){return c instanceof org.telegram.tgnet.TLRPC.TL_channel;}}')
ms=(src/'org/telegram/messenger/MessageObject.java').read_text()
def method(source,marker):
 a=source.index(marker);i=source.index('{',a)+1;depth=1
 while depth:
  depth+=(source[i]=='{')-(source[i]=='}');i+=1
 return source[a:i]
put('org/telegram/messenger/MessageObject.java','package org.telegram.messenger;import org.telegram.tgnet.TLRPC;public class MessageObject {static boolean isOut(TLRPC.Message m){return m.out;}'+method(ms,'    public static long getDialogId(TLRPC.Message message)')+'}')
s=(src/'org/telegram/messenger/JgBotHistory.java').read_text()
helpers='\n'.join(method(s,m) for m in ['    private static byte[] encode(', '    private static TLRPC.Message decode(', '    private static TLRPC.Peer peer(', '    private static TLRPC.Message botApiMessage(', '    private static void storeBotApiUser(', '    private static void importPeer('])
put('Test.java','''import org.telegram.tgnet.*;import org.telegram.messenger.*;import android.content.ContentValues;import android.database.sqlite.SQLiteDatabase;import org.json.JSONObject;import java.io.*;
public class Test {
'''+helpers+'''
static void ok(boolean b){if(!b)throw new AssertionError();}
static JSONObject user(long id,String name){return new JSONObject().put("id",id).put("first_name",name);}
public static void main(String[]args)throws Exception{
SQLiteDatabase db=new SQLiteDatabase();long bot=900;
JSONObject chat=user(44,"Алиса").put("type","private");
JSONObject input=new JSONObject().put("message_id",17).put("date",1700000000).put("chat",chat).put("from",user(44,"Алиса")).put("text","/start twice").put("reply_to_message",new JSONObject().put("message_id",12));
TLRPC.Message m=botApiMessage(db,0,bot,input);ok(m.dialog_id==44&&!m.out&&m.id==17&&m.date==1700000000&&m.reply_to.reply_to_msg_id==12);
TLRPC.Message restored=decode(encode(m),44);ok(restored.message.equals("/start twice")&&restored.from_id.user_id==44&&restored.reply_to.reply_to_msg_id==12);ok(peer(restored).user_id==44);
try{decode(encode(m),45);throw new AssertionError();}catch(IllegalArgumentException expected){}
input.put("from",user(bot,"bot"));m=botApiMessage(db,0,bot,input);ok(m.out&&m.peer_id.user_id==44);ok(decode(encode(m),44).out);
JSONObject supergroup=new JSONObject().put("id",-1000000000123L).put("type","supergroup").put("title","Group");input.put("chat",supergroup).put("from",user(44,"Алиса"));m=botApiMessage(db,0,bot,input);ok(m.dialog_id==-123&&m.peer_id.channel_id==123);ok(decode(encode(m),-123).peer_id.channel_id==123);
JSONObject group=new JSONObject().put("id",-321).put("type","group").put("title","Basic");input.put("chat",group);m=botApiMessage(db,0,bot,input);ok(m.dialog_id==-321&&m.peer_id.chat_id==321);
input.remove("text");ok(botApiMessage(db,0,bot,input)==null);ok(((Long)db.metadata[2])==-321); // metadata only, no invented media
input.put("chat",supergroup.put("id",-123));try{botApiMessage(db,0,bot,input);throw new AssertionError();}catch(IOException expected){}
TLRPC.TL_user u=new TLRPC.TL_user();u.id=88;u.first_name="Name";u.flags=2;importPeer(db,88,"user",encode(u));
try{importPeer(db,89,"user",encode(u));throw new AssertionError();}catch(IOException expected){}
System.out.println("PASS production import helpers + real TL: private/incoming/outgoing, /start, dates, reply, basic/supergroup IDs, metadata-only media, peer mismatch rejection and serialization roundtrip");}}
''')
subprocess.run(['javac','-cp',str(compiled),'-d',str(w/'classes')]+[str(p) for p in w.rglob('*.java')],check=True)
subprocess.run(['java','-cp',str(w/'classes')+':'+str(compiled),'Test'],check=True)
