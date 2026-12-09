"""Run production settings policy: upgrade default, explicit opt-in and account isolation."""
from pathlib import Path
import subprocess
import tempfile
root = Path(__file__).resolve().parents[2]
with tempfile.TemporaryDirectory() as td:
    p = Path(td)
    src = (root / 'TMessagesProj/src/main/java/org/telegram/messenger/JgLocalPremium.java').read_text()
    (p / 'JgLocalPremium.java').write_text(src.replace('package org.telegram.messenger;', ''))
    (p / 'OptIn.java').write_text('''
class UserConfig {
 static UserConfig[] users={new UserConfig(),new UserConfig()}; long id=10;
 static UserConfig getInstance(int a){return users[a];} long getClientUserId(){return id;}
}
class JgSettingsStore {
 static JgSettingsStore[] stores={new JgSettingsStore(),new JgSettingsStore()};
 java.util.Map<String,Object> data=new java.util.HashMap<>();
 static JgSettingsStore account(int a){return stores[a];}
 boolean getBoolean(String k,boolean d){return (boolean)data.getOrDefault(k,d);}
 long getLong(String k,long d){return (long)data.getOrDefault(k,d);}
 int getInt(String k,int d){return (int)data.getOrDefault(k,d);}
}
public class OptIn {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  JgSettingsStore s=JgSettingsStore.account(0);
  s.data.put(JgLocalPremium.MASTER,true);s.data.put(JgLocalPremium.OWNER,10L);
  s.data.put("Jg_LocalTranscribe",true);
  check(JgLocalPremium.enabled(0));check(!JgLocalPremium.transcribe(0));
  s.data.put(JgLocalPremium.TRANSCRIBE,true);check(JgLocalPremium.transcribe(0));
  check(!JgLocalPremium.transcribe(1));
  UserConfig.users[0].id=11;check(!JgLocalPremium.transcribe(0));
  UserConfig.users[0].id=10;check(JgLocalPremium.transcribe(0));
  s.data.put(JgLocalPremium.MASTER,false);check(!JgLocalPremium.transcribe(0));
  s.data.put(JgLocalPremium.MASTER,true);s.data.put(JgLocalPremium.TRANSCRIBE,false);
  check(!JgLocalPremium.transcribe(0));
  System.out.println("PASS offline ASR opt-in: legacy setting ignored, explicit enable, OFF, master and account ownership");
 }
}
''')
    subprocess.run(['javac', '-d', td, str(p/'JgLocalPremium.java'), str(p/'OptIn.java')], check=True)
    subprocess.run(['java', '-cp', td, 'OptIn'], check=True)
