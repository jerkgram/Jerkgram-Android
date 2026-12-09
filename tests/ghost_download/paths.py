#!/usr/bin/env python3
# JG: execute the actual ghost path helper with independent account databases.
import pathlib, tempfile, subprocess
root=pathlib.Path(__file__).resolve().parents[2]
d=pathlib.Path(tempfile.mkdtemp(prefix='jg-paths-'))
def put(p,s):
 f=d/p; f.parent.mkdir(parents=True,exist_ok=True); f.write_text(s)
put('org/telegram/messenger/JgGhostPaths.java',(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgGhostPaths.java').read_text())
put('org/telegram/tgnet/TLObject.java','package org.telegram.tgnet; public class TLObject {}')
put('org/telegram/tgnet/TLRPC.java','''package org.telegram.tgnet; public class TLRPC {public static class Location {public long volume_id;public int dc_id,local_id;public byte[] key;}public static class PhotoSize extends TLObject {public Location location; public int size;}public static class Document extends TLObject {public long id;public int dc_id;public byte[] key;public int kind;}}''')
put('org/telegram/messenger/MessageObject.java','''package org.telegram.messenger;import org.telegram.tgnet.TLRPC;public class MessageObject {public static boolean isVoiceDocument(TLRPC.Document d){return d.kind==1;}public static boolean isVideoDocument(TLRPC.Document d){return d.kind==2;}}''')
put('org/telegram/messenger/FileLoader.java','''package org.telegram.messenger;public class FileLoader {public static final int MEDIA_DIR_CACHE=4,MEDIA_DIR_IMAGE=0,MEDIA_DIR_AUDIO=1,MEDIA_DIR_VIDEO=2,MEDIA_DIR_DOCUMENT=3; int account;FileLoader(int a){account=a;}public static FileLoader getInstance(int a){return new FileLoader(a);}public FileLoader getFileDatabase(){return this;}public String getPath(long id,int dc,int type,boolean q){if(q)throw new AssertionError("blocking queue");return "/account"+account+"/"+id+"_"+dc+"_"+type;}}''')
put('org/telegram/messenger/Test.java','''package org.telegram.messenger;import org.telegram.tgnet.*;public class Test {public static void main(String[] args){for(int a=0;a<4;a++){TLRPC.PhotoSize p=new TLRPC.PhotoSize();p.location=new TLRPC.Location();p.location.volume_id=-5357111720918326598L;p.location.local_id=121;p.location.dc_id=2;String expect="/account"+a+"/"+p.location.volume_id+"_"+(2+(121<<16))+"_0";if(!JgGhostPaths.mapped(a,p).toString().equals(expect))throw new AssertionError();for(int kind=0;kind<3;kind++){TLRPC.Document doc=new TLRPC.Document();doc.id=99;doc.dc_id=4;doc.kind=kind;int t=kind==0?3:kind;if(!JgGhostPaths.mapped(a,doc).toString().equals("/account"+a+"/99_4_"+t))throw new AssertionError();doc.key=new byte[1];if(!JgGhostPaths.mapped(a,doc).toString().endsWith("_4"))throw new AssertionError();}}if(JgGhostPaths.mapped(0,new TLRPC.PhotoSize())!=null)throw new AssertionError();System.out.println("PASS: actual ghost resolver uses all 4 owner databases, correct photo key/dirs, documents/voice/video/encrypted, no queue wait");}}''')
subprocess.run(['javac','-d',str(d/'classes')]+[str(p) for p in d.rglob('*.java')],check=True)
subprocess.run(['java','-cp',str(d/'classes'),'org.telegram.messenger.Test'],check=True)
# JG: native name must preserve its extension; old bare stems missed .jpg/.mp4 files.
for name in ('JgGhostPhoto','JgGhostDocument'):
 s=(root/f'TMessagesProj/src/main/java/org/telegram/messenger/{name}.java').read_text()
 assert 'String base = FileLoader.getAttachFileName(' in s
 assert 'JgGhostPaths.mapped(account,' in s
