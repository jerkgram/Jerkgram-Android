"""Production capacity persistence with Android preference doubles (not a device test)."""
from pathlib import Path
import subprocess,tempfile
r=Path(__file__).resolve().parents[2]
with tempfile.TemporaryDirectory() as d:
 p=Path(d)
 def put(name,text):
  f=p/name; f.parent.mkdir(parents=True,exist_ok=True);f.write_text(text)
 put('android/content/Context.java','''package android.content; public class Context {
public static int MODE_PRIVATE=0; public final Prefs prefs=new Prefs();
public Prefs getSharedPreferences(String n,int m){if(!n.equals("jg_account_slots"))throw new AssertionError();return prefs;}
public static class Prefs {public int value=5; public boolean fail=false; int staged;
public int getInt(String k,int d){return value;}public Prefs edit(){return this;}
public Prefs putInt(String k,int v){staged=v;return this;}
public boolean commit(){if(fail)return false;value=staged;return true;}}
}''')
 put('org/telegram/messenger/ApplicationLoader.java','package org.telegram.messenger; public class ApplicationLoader {public static android.content.Context applicationContext=new android.content.Context();}')
 put('org/telegram/messenger/UserConfig.java','package org.telegram.messenger; public class UserConfig {public static final int MAX_ACCOUNT_COUNT=JgAccountSlots.capacity();}')
 put('org/telegram/messenger/JgAccountSlots.java',(r/'TMessagesProj/src/main/java/org/telegram/messenger/JgAccountSlots.java').read_text())
 put('org/telegram/messenger/Test.java','''package org.telegram.messenger; public class Test {
static void check(boolean b){if(!b)throw new AssertionError();}
public static void main(String[]args){
ApplicationLoader.applicationContext.prefs.value=Integer.parseInt(args[0]);
int initial=UserConfig.MAX_ACCOUNT_COUNT;check(initial==Integer.parseInt(args[0]));
check(JgAccountSlots.expandAfterRestart());check(JgAccountSlots.capacity()==initial+1);
check(UserConfig.MAX_ACCOUNT_COUNT==initial); // no live array resizing
check(JgAccountSlots.expandAfterRestart());check(JgAccountSlots.capacity()==initial+1);
ApplicationLoader.applicationContext.prefs.value=initial;ApplicationLoader.applicationContext.prefs.fail=true;
check(!JgAccountSlots.expandAfterRestart());check(JgAccountSlots.capacity()==initial);
}}
''')
 subprocess.run(['javac','-d',d,*map(str,p.rglob('*.java'))],check=True)
 for cap in (5,6,20,64):subprocess.run(['java','-cp',d,'org.telegram.messenger.Test',str(cap)],check=True)
print('PASS: capacity 5/6/20/64, persisted expansion, repeat prompt, frozen process capacity, failed write')
