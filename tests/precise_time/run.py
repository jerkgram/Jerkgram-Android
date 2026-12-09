"""Execute the production presentation helper with host locale/storage adapters.
Android UI layout and last-seen server privacy are not simulated by this test.
"""
from pathlib import Path
import subprocess, tempfile
root = Path(__file__).resolve().parents[2]
java = root / 'TMessagesProj/src/main/java/org/telegram'
with tempfile.TemporaryDirectory() as tmp:
    d = Path(tmp)
    p = d / 'org/telegram/messenger'
    p.mkdir(parents=True)
    (p / 'JgMessageTime.java').write_text((java / 'messenger/JgMessageTime.java').read_text())
    (p / 'JgSettingsStore.java').write_text('''package org.telegram.messenger;
public class JgSettingsStore {
 static JgSettingsStore[] stores={new JgSettingsStore(),new JgSettingsStore()};
 public static class Keys { public static String MESSAGE_SECONDS="seconds",EXTENDED_TIMESTAMPS="extended"; }
 java.util.Map<String,Boolean> values=new java.util.HashMap<>();
 public static JgSettingsStore account(int a){return stores[a];}
 public boolean getBoolean(String k,boolean fallback){return values.getOrDefault(k,fallback);}
 public void setBoolean(String k,boolean v){values.put(k,v);}
}''')
    (p / 'R.java').write_text('package org.telegram.messenger; public class R { public static class string { public static int JgTimestampUnavailable=1; } }')
    (p / 'LocaleController.java').write_text('''package org.telegram.messenger;
public class LocaleController {
 public static String getString(int id){return "Time unavailable";}
 static LocaleController singleton=new LocaleController();
 public static String zone="UTC",pattern="HH:mm";
 public static LocaleController getInstance(){return singleton;}
 static java.text.SimpleDateFormat fmt(String p){java.text.SimpleDateFormat f=new java.text.SimpleDateFormat(p,java.util.Locale.US);f.setTimeZone(java.util.TimeZone.getTimeZone(zone));return f;}
 public java.text.SimpleDateFormat getFormatterDay(){return fmt(pattern);}
 public java.text.SimpleDateFormat getFormatterDayWithSeconds(){return fmt(pattern.equals("HH:mm")?"HH:mm:ss":"hh:mm:ss a");}
 public static String formatDateChat(int sec){return fmt("yyyy-MM-dd").format(sec*1000L);}
}''')
    (p / 'TimeTest.java').write_text('''package org.telegram.messenger;
public class TimeTest {
 static void eq(String a,String b){if(!a.equals(b))throw new AssertionError(a+" != "+b);}
 public static void main(String[] args){
  int t=(int)java.time.Instant.parse("2026-03-29T00:59:38Z").getEpochSecond();
  eq(JgMessageTime.details(0,0),"Time unavailable");eq(JgMessageTime.time(0,-1),"Time unavailable");
  eq(JgMessageTime.time(0,t),"00:59");
  JgSettingsStore.account(0).setBoolean(JgSettingsStore.Keys.MESSAGE_SECONDS,true);
  eq(JgMessageTime.time(0,t),"00:59:38");eq(JgMessageTime.time(1,t),"00:59");
  LocaleController.zone="Europe/Berlin";
  eq(JgMessageTime.time(0,t),"01:59:38");eq(JgMessageTime.time(0,t+60),"03:00:38");
  LocaleController.zone="Asia/Kolkata";
  eq(JgMessageTime.time(0,t),"06:29:38");
  LocaleController.zone="UTC";LocaleController.pattern="hh:mm a";
  eq(JgMessageTime.time(0,t),"12:59:38 AM");
  JgSettingsStore.account(0).setBoolean(JgSettingsStore.Keys.MESSAGE_SECONDS,false);
  JgSettingsStore.account(0).setBoolean(JgSettingsStore.Keys.EXTENDED_TIMESTAMPS,true);
  eq(JgMessageTime.details(0,t),"2026-03-29 12:59:38 AM");
  LocaleController.pattern="HH:mm";
  eq(JgMessageTime.details(0,Integer.MAX_VALUE),"2038-01-19 03:14:07");
  System.out.println("PASS timestamps: account isolation, OFF/ON, DST, half-hour zone, 12/24h, epoch multiplication, details");
 }
}''')
    subprocess.run(['javac','-d',tmp]+[str(f) for f in p.glob('*.java')],check=True)
    subprocess.run(['java','-cp',tmp,'org.telegram.messenger.TimeTest'],check=True)
locale=(java/'messenger/LocaleController.java').read_text()
assert 'user.status.expires > 0 && JgSettingsStore.account(currentAccount)' in locale
cell=(java/'ui/Cells/ChatMessageCell.java').read_text()
assert 'formatPmEditedDate(editDate, org.telegram.messenger.JgMessageTime.showsSeconds(current.currentAccount))' in cell
assert 'formatSeenDate(date, org.telegram.messenger.JgMessageTime.showsSeconds(current.currentAccount))' in cell
print('PASS source guards: exact status gating and edited/Saved-message formatter integration')

chat=(java/'ui/ChatActivity.java').read_text()
assert 'for (MessageObject message : messages) message.forceUpdate = true;' in chat
print('PASS source guard: preference changes invalidate cached message time layout')
