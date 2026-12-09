"""Run the production document resolver on real files with isolated receipt directories."""
from pathlib import Path
import tempfile
import subprocess
root = Path(__file__).resolve().parents[2]
with tempfile.TemporaryDirectory() as tmp:
    d = Path(tmp)
    def put(name, text):
        p = d / name
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text)
    put('org/telegram/messenger/JgGhostDocument.java',
        (root/'TMessagesProj/src/main/java/org/telegram/messenger/JgGhostDocument.java').read_text())
    put('org/telegram/tgnet/TLRPC.java', '''package org.telegram.tgnet;
public class TLRPC { public static class Document {public long size=64; public String localPath;}
public static class Media {public Document document=new Document();}
public static class Message {public int id;public long dialog_id;public String attachPath;public Media media=new Media();}}''')
    put('org/telegram/messenger/Test.java', '''package org.telegram.messenger;
import java.io.*;import java.nio.file.*;import org.telegram.tgnet.TLRPC;
class MessageObject {static long getDialogId(TLRPC.Message m){return m.dialog_id;}}
class JgReceivedMedia {static File dir;static File retainedFile(int a,long d,int id,TLRPC.Message m){return new File(dir,a+"_"+d+"_"+id);}}
class JgGhostPaths {static File mapped(int a,TLRPC.Document d){return null;}}
class FileLoader {static final int MEDIA_DIR_VIDEO=1,MEDIA_DIR_AUDIO=2,MEDIA_DIR_DOCUMENT=3,MEDIA_DIR_CACHE=4;
static FileLoader getInstance(int a){return new FileLoader();}File getPathToAttach(TLRPC.Document d,Object o,boolean x,boolean y){return new File(JgReceivedMedia.dir,"absent");}
static String getAttachFileName(TLRPC.Document d){return "absent";}static File getDirectory(int x){return JgReceivedMedia.dir;}}
public class Test {
static void ok(boolean b){if(!b)throw new AssertionError();}
public static void main(String[]args)throws Exception {
JgReceivedMedia.dir=new File(args[0]);TLRPC.Message m=new TLRPC.Message();m.id=7;m.dialog_id=-9;
File full=JgReceivedMedia.retainedFile(0,-9,7,m);Files.write(full.toPath(),new byte[64]);
ok(JgGhostDocument.find(0,m,null,null).equals(full));
ok(JgGhostDocument.find(1,m,null,null)==null);
m.dialog_id=-10;ok(JgGhostDocument.find(0,m,null,null)==null);m.dialog_id=-9;
Files.write(full.toPath(),new byte[12]);ok(JgGhostDocument.find(0,m,null,null)==null);
File cache=new File(args[0],"cache");Files.write(cache.toPath(),new byte[64]);
ok(JgGhostDocument.find(0,m,null,cache.toString()).equals(cache));
System.out.println("PASS production document resolver: receipt original, account/peer isolation, partial rejection, cache fallback");
}}
''')
    subprocess.run(['javac','-d',tmp,*map(str,d.rglob('*.java'))], check=True)
    subprocess.run(['java','-cp',tmp,'org.telegram.messenger.Test',tmp], check=True)
