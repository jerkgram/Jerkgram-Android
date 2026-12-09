"""Execute the production exporter with an in-memory Android resolver, not a device test."""
from pathlib import Path
import tempfile, subprocess
root=Path(__file__).resolve().parents[2]
with tempfile.TemporaryDirectory() as tmp:
 d=Path(tmp)
 sources={
 'android/net/Uri.java': 'package android.net; public class Uri { public final String value; public Uri(String v){value=v;} public static Uri fromFile(java.io.File f){return new Uri(f.toString());} }',
 'android/os/Build.java': 'package android.os; public class Build { public static class VERSION {public static int SDK_INT=29;} }',
 'android/os/Environment.java': 'package android.os; public class Environment {public static final String DIRECTORY_MOVIES="Movies",DIRECTORY_PICTURES="Pictures",DIRECTORY_DOWNLOADS="Download";public static java.io.File getExternalStoragePublicDirectory(String d){return new java.io.File(System.getProperty("java.io.tmpdir"),d);} }',
 'android/content/ContentValues.java': 'package android.content; public class ContentValues extends java.util.HashMap<String,Object> {public void put(String k,String v){super.put(k,v);}public void put(String k,Integer v){super.put(k,v);} }',
 'android/content/ContentResolver.java': '''package android.content; import android.net.Uri;import java.io.*;
 public class ContentResolver {
 public boolean failInsert,failOpen,failWrite,failPublish; public int deleted,published,inserted; public String collection; public ContentValues initial; public ByteArrayOutputStream bytes;
 public Uri insert(Uri u,ContentValues v){inserted++;collection=u.value;initial=new ContentValues();initial.putAll(v);return failInsert?null:new Uri("output");}
 public OutputStream openOutputStream(Uri u){bytes=new ByteArrayOutputStream();if(failOpen)return null;return new FilterOutputStream(bytes){public void write(byte[] b,int o,int n)throws IOException{if(failWrite)throw new IOException("disk full");out.write(b,o,n);}};}
 public int update(Uri u,ContentValues v,String w,String[] a){if(failPublish)return 0;if(!Integer.valueOf(0).equals(v.get("pending")))throw new AssertionError();published++;return 1;}
 public int delete(Uri u,String w,String[] a){deleted++;return 1;}
 }''',
 'android/provider/MediaStore.java': '''package android.provider;import android.net.Uri;public class MediaStore {
 public static final String VOLUME_EXTERNAL_PRIMARY="external_primary";
 public static class MediaColumns {public static final String DISPLAY_NAME="name",MIME_TYPE="mime",RELATIVE_PATH="path",IS_PENDING="pending";}
 public static class Video {public static class Media {public static Uri getContentUri(String v){return new Uri("video");}}}
 public static class Downloads {public static Uri getContentUri(String v){return new Uri("downloads");}} public static class Images {public static class Media {public static Uri getContentUri(String v){return new Uri("photo");}}}
 }''',
 'org/telegram/messenger/JgProtectedFiles.java': 'package org.telegram.messenger;class JgProtectedFiles {static String name(String n,String f){return n==null?f:n;}static void copy(java.io.File a,java.io.File b,long n)throws Exception{throw new UnsupportedOperationException("legacy not tested");}}',
 'org/telegram/messenger/AndroidUtilities.java': 'package org.telegram.messenger;class AndroidUtilities {static void addMediaToGallery(java.io.File f){}}',
 'org/telegram/messenger/Test.java': '''package org.telegram.messenger;import java.nio.file.*;import java.io.*;import android.content.*;
 public class Test {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
 File base=Files.createTempDirectory("archive").toFile();ApplicationLoader.base=base;File root=new File(base,"jg_protected/a0/u1/retained");root.mkdirs();byte[] original=new byte[150000];new java.util.Random(7).nextBytes(original);
 for(boolean video:new boolean[]{false,true}){
 File f=new File(root,"-10_2"+(video?".mp4":".jpg"));Files.write(f.toPath(),original);
 ContentResolver r=new ContentResolver();JgProtectedExport.save(r,0,1,f,video?1:0,f.getName(),video?"video/mp4":"image/jpeg");
 check(java.util.Arrays.equals(original,r.bytes.toByteArray()));check(r.published==1&&r.deleted==0);
 check(r.collection.equals(video?"video":"photo"));check(r.initial.get("mime").equals(video?"video/mp4":"image/jpeg"));check(r.initial.get("pending").equals(1));
 for(int fault=0;fault<4;fault++){
 r=new ContentResolver();r.failInsert=fault==0;r.failOpen=fault==1;r.failWrite=fault==2;r.failPublish=fault==3;
 try{JgProtectedExport.save(r,0,1,f,video?1:0,f.getName(),video?"video/mp4":"image/jpeg");throw new AssertionError("failure swallowed");}catch(IOException expected){}
 check(r.published==0);check(r.deleted==(fault==0?0:1));check(java.util.Arrays.equals(original,Files.readAllBytes(f.toPath())));
 }
 }
 for(String name:new String[]{"archive.db","10_3.jpg"}){
 File f=new File(root,name);Files.write(f.toPath(),name.equals("10_3.jpg")?new byte[0]:original);
 ContentResolver r=new ContentResolver();try{JgProtectedExport.save(r,0,1,f,0,f.getName(),"image/jpeg");throw new AssertionError();}catch(IOException expected){}check(r.inserted==0);
 }
 File foreign=Files.createTempDirectory("other-account").resolve("1_2.jpg").toFile();Files.write(foreign.toPath(),original);
 File link=new File(root,"1_2.jpg");Files.createSymbolicLink(link.toPath(),foreign.toPath());
 for(File f:new File[]{foreign,link}){ContentResolver r=new ContentResolver();try{JgProtectedExport.save(r,0,1,f,0,f.getName(),"image/jpeg");throw new AssertionError();}catch(IOException expected){}check(r.inserted==0);}
 System.out.println("PASS actual exporter: photo/video bytes, pending publication, insert/open/write/publish failures, rollback, account boundary, symlink and private DB rejection");
 }}'''
 }
 sources['org/telegram/messenger/JgProtectedExport.java']=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgProtectedExport.java').read_text()
 sources['org/telegram/messenger/ApplicationLoader.java']='package org.telegram.messenger;class ApplicationLoader {static java.io.File base;static ApplicationLoader applicationContext=new ApplicationLoader();java.io.File getFilesDir(){return base;}}'
 sources['org/telegram/messenger/UserConfig.java']='package org.telegram.messenger;class UserConfig {static UserConfig getInstance(int a){return new UserConfig();}long getClientUserId(){return 1;}}' 
 for name,body in sources.items():
  p=d/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(body)
 subprocess.run(['javac','-d',str(d)]+[str(p) for p in d.rglob('*.java')],check=True)
 subprocess.run(['java','-cp',str(d),'org.telegram.messenger.Test'],check=True)
