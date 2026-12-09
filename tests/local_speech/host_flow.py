#!/usr/bin/env python3
"""Execute production PCM/ZIP code; source assertions are not device inference tests."""
from pathlib import Path
import subprocess, tempfile
root=Path(__file__).resolve().parents[2]
source=root/'TMessagesProj/src/main/java/org/telegram/messenger/JgSpeechFiles.java'
java=r'''
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.zip.*;
import org.telegram.messenger.JgSpeechFiles;
public class SpeechTest {
 static void check(boolean x) { if (!x) throw new AssertionError(); }
 static byte[] zip(String... names) throws Exception {
  ByteArrayOutputStream data=new ByteArrayOutputStream();
  try(ZipOutputStream z=new ZipOutputStream(data)) {
   for(String n:names) { z.putNextEntry(new ZipEntry(n)); z.write(new byte[]{1,2,3}); z.closeEntry(); }
  }
  return data.toByteArray();
 }
 static void rejects(byte[] input, File dir) throws Exception {
  try { JgSpeechFiles.extract(new ByteArrayInputStream(input), dir, "model"); throw new AssertionError(); }
  catch(IOException expected) {}
 }
 public static void main(String[] args) throws Exception {
  ByteBuffer stereo=ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
  stereo.putShort((short)32767).putShort((short)32767).putShort((short)-32768).putShort((short)32767).flip();
  short[] pcm=JgSpeechFiles.mono(stereo,2); check(pcm.length==2 && pcm[0]==32767 && pcm[1]==0);
  ByteBuffer mono=ByteBuffer.wrap(new byte[]{0, -128, -1, 127});
  pcm=JgSpeechFiles.mono(mono,1); check(pcm[0]==-32768 && pcm[1]==32767);
  for(int channels:new int[]{0,9}) try { JgSpeechFiles.mono(ByteBuffer.allocate(0),channels); throw new AssertionError(); } catch(IOException expected) {}
  try { JgSpeechFiles.mono(ByteBuffer.allocate(3),1); throw new AssertionError(); } catch(IOException expected) {}
  File base=Files.createTempDirectory("speech-model").toFile();
  try {
   File good=new File(base,"good");
   JgSpeechFiles.extract(new ByteArrayInputStream(zip("model/am/final.mdl","model/conf/model.conf")),good,"model");
   check(new File(good,"am/final.mdl").length()==3);
   rejects(zip("model/../escape"),new File(base,"bad")); check(!new File(base,"escape").exists());
   rejects(zip("wrong/am/final.mdl"),new File(base,"bad"));
   rejects(zip("model/conf/model.conf"),new File(base,"incomplete"));
   String[] entries=new String[2001]; for(int i=0;i<entries.length;i++) entries[i]="model/"+i;
   rejects(zip(entries),new File(base,"many"));
   JgSpeechFiles.delete(good); check(!good.exists());
  } finally { JgSpeechFiles.delete(base); }
  System.out.println("PASS production PCM: mono/stereo, saturation bounds, malformed frames; ZIP: valid model, traversal/root/incomplete/entry limits and cleanup");
 }
}
'''
with tempfile.TemporaryDirectory() as work:
 p=Path(work);(p/'SpeechTest.java').write_text(java)
 subprocess.run(['javac','-d',str(p),str(source),str(p/'SpeechTest.java')],check=True)
 subprocess.run(['java','-cp',str(p),'SpeechTest'],check=True)
def read(path):return (root/'TMessagesProj/src/main/java/org/telegram'/path).read_text()
speech=read('messenger/JgLocalSpeech.java')
assert 'AudioRecord' not in speech and 'SpeechRecognizer' not in speech and 'sendRequest' not in speech
assert 'new SynchronousQueue<>()' in speech and 'generations.get(account) == generation' in speech
assert 'JgProtectedResources.acquire(message, ACCESS' in speech
assert 'prepareModel(language, active)' in speech
assert 'getNoBackupFilesDir' in speech and 'setInstanceFollowRedirects(false)' in speech
assert 'sampleRate * 600L' in speech and 'decoder.releaseOutputBuffer(index, false)' in speech
assert 'recognizer.close()' in speech and 'model.close()' in speech and 'extractor.release()' in speech
button=read('ui/Components/TranscribeButton.java')
assert button.index('JgLocalSpeech.available(parent.getMessageObject())') < button.index('boolean processClick')
assert 'JgLocalSpeech.isTranscribing(messageObject)' in button
assert 'text=" + finalText' not in button
chat=read('ui/ChatActivity.java')
assert 'transcriptionId != 0 && messages.get(a).messageOwner.voiceTranscriptionId == transcriptionId' in chat
icons=read('ui/Cells/AppIconsSelectorCell.java')
assert icons.count('!org.telegram.messenger.JgLocalPremium.enabled(currentAccount)')==3
assert 'holderView.bind(icon, currentAccount)' in icons
rules=(root/'TMessagesProj/proguard-rules.pro').read_text()
assert '-keep class org.vosk.**' in rules and '-keep class com.sun.jna.**' in rules
print('PASS source guards: local routing, account/lifecycle, bounded jobs, decoder cleanup, zero-ID targeting, private model storage, icon ownership, native keep rules')
print('NOT TESTED: Android codec/Vosk inference, launcher, APK, phone performance')
