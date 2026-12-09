#!/usr/bin/env python3
"""Host tests compile real amount/presentation code against minimal Android-owner doubles."""
import pathlib, subprocess, tempfile
ROOT = pathlib.Path(__file__).resolve().parents[2]
SRC = ROOT / 'TMessagesProj/src/main/java'
with tempfile.TemporaryDirectory() as tmp:
    d = pathlib.Path(tmp)
    files = {
    'org/telegram/messenger/UserConfig.java': '''package org.telegram.messenger;
public class UserConfig { public long id; static UserConfig[] a={new UserConfig(),new UserConfig()};
public static UserConfig getInstance(int n){return a[n];} public long getClientUserId(){return id;} }''',
    'org/telegram/messenger/JgSettingsStore.java': '''package org.telegram.messenger;
import java.util.*;
public class JgSettingsStore { static JgSettingsStore[] a={new JgSettingsStore(),new JgSettingsStore()};
Map<String,Object> m=new HashMap<>(); public static JgSettingsStore account(int n){return a[n];}
public boolean getBoolean(String k,boolean d){return (boolean)m.getOrDefault(k,d);}
public String getString(String k,String d){return (String)m.getOrDefault(k,d);}
public void setLocalBalance(String k,boolean e,String v,String s){m.put(k,e);m.put(v,s);} }''',
    'org/telegram/messenger/NotificationCenter.java': '''package org.telegram.messenger;
public class NotificationCenter { public static int jgLocalBalanceChanged=1; static NotificationCenter n=new NotificationCenter();
public static NotificationCenter getInstance(int a){return n;} public void postNotificationName(int e){} }''',
    'org/telegram/tgnet/tl/TL_stars.java': '''package org.telegram.tgnet.tl;
public class TL_stars { public static class StarsAmount { public long amount; public int nanos; }
public static class TL_starsAmount extends StarsAmount {} }''',
    'org/telegram/messenger/BalanceTest.java': '''package org.telegram.messenger;
import java.util.Objects;
import org.telegram.tgnet.tl.TL_stars;
public class BalanceTest {
 static int checks; static void eq(Object a,Object b){checks++;if(!Objects.equals(a,b))throw new AssertionError(a+" != "+b);}
 public static void main(String[] args){
  for(boolean gram:new boolean[]{false,true}){
   for(String s:new String[]{"0","100","125.5","0.000000001","123.123456789"})eq(JgBalanceAmount.parse(s,gram),s);
   eq(JgBalanceAmount.parse("125,5",gram),"125.5");
   eq(JgBalanceAmount.parse(" 1\\u00a0000,500 ",gram),"1000.5");
   eq(JgBalanceAmount.parse(".5",gram),"0.5");
   for(String s:new String[]{"",".","1.","-1","NaN","1e3","1.2.3","0.0000000001","999999999999999999999"})eq(JgBalanceAmount.parse(s,gram),null);
   for(long add:new long[]{100,1000,10000})eq(JgBalanceAmount.add("0.5",add,gram),add+".5");
  }
  eq(JgBalanceAmount.nano("0.000000001"),1L);
  eq(JgBalanceAmount.parse("9223372036.854775807",true),"9223372036.854775807");
  eq(JgBalanceAmount.nano("9223372036.854775807"),Long.MAX_VALUE);
  eq(JgBalanceAmount.parse("9223372036.854775808",true),null);
  eq(JgBalanceAmount.parse("9223372036854775807",false),"9223372036854775807");
  eq(JgBalanceAmount.parse("9223372036854775808",false),null);
  eq(JgBalanceAmount.add("9223372036.854775807",100,true),"9223372036.854775807");
  eq(JgBalanceAmount.add("9223372036854775807",100,false),"9223372036854775807");
  UserConfig.getInstance(0).id=123; UserConfig.getInstance(1).id=456;
  TL_stars.StarsAmount real=new TL_stars.TL_starsAmount(); real.amount=7;
  eq(JgLocalBalance.stars(0,real),real); eq(JgLocalBalance.gram(0,9),9L);
  JgLocalBalance.commit(0,123,false,true,"100000.000000001");
  eq(JgLocalBalance.stars(0,real).amount,100000L); eq(JgLocalBalance.stars(0,real).nanos,1);
  eq(real.amount,7L); eq(real.nanos,0); eq(JgLocalBalance.gram(0,9),9L);
  eq(JgLocalBalance.stars(1,real),real);
  JgLocalBalance.commit(0,123,true,true,"500.75");eq(JgLocalBalance.gram(0,9),500750000000L);
  eq(JgLocalBalance.stars(0,real).amount,100000L);
  JgLocalBalance.commit(0,123,false,false,"100000.000000001");eq(JgLocalBalance.stars(0,real),real);
  eq(JgLocalBalance.gram(0,9),500750000000L);
  JgLocalBalance.commit(0,123,true,true,"bad");eq(JgLocalBalance.gram(0,9),500750000000L);
  JgLocalBalance.commit(0,123,true,true,"0");eq(JgLocalBalance.gram(0,9),0L);
  JgLocalBalance.commit(0,123,true,false,"0");eq(JgLocalBalance.gram(0,9),9L);
  real.amount=99;eq(JgLocalBalance.stars(0,real).amount,99L);
  JgLocalBalance.commit(0,123,false,true,"42");real.amount=101;eq(JgLocalBalance.stars(0,real).amount,42L);
  UserConfig.getInstance(0).id=789;eq(JgLocalBalance.stars(0,real),real);
  JgLocalBalance.commit(0,123,false,true,"999");eq(JgLocalBalance.enabled(0,false),false);
  UserConfig.getInstance(0).id=123;eq(JgLocalBalance.stars(0,real).amount,42L);
  System.out.println(checks+" host assertions passed (persistence/Android lifecycle not simulated)");
 }
}'''
    }
    for path, text in files.items():
        p=d/path; p.parent.mkdir(parents=True,exist_ok=True); p.write_text(text)
    sources=list(d.rglob('*.java')) + [SRC / ('org/telegram/messenger/'+n+'.java') for n in ['JgBalanceAmount','JgLocalBalance']]
    subprocess.run(['javac','-d',str(d/'classes'),*map(str,sources)],check=True)
    subprocess.run(['java','-cp',str(d/'classes'),'org.telegram.messenger.BalanceTest'],check=True)
# Guard the financial boundary: these actual owners must never read local display amounts.
for path in ['org/telegram/ui/Stars/StarsController.java','org/telegram/ui/Wallet/WalletSendEnterAmount.java','org/telegram/ui/Stars/StarGiftSheet.java']:
    assert 'JgLocalBalance' not in (SRC/path).read_text(), path
print('Financial-owner source guards passed')
