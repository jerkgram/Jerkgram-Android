from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[2];d=Path(tempfile.mkdtemp())
def put(p,s):
 f=d/p;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(s)
put('org/telegram/messenger/JgStoryPrivacy.java',(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgStoryPrivacy.java').read_text())
put('org/telegram/tgnet/TLObject.java','package org.telegram.tgnet; public class TLObject {}')
put('org/telegram/tgnet/tl/TL_stories.java','''package org.telegram.tgnet.tl;import org.telegram.tgnet.*;import java.util.*;public class TL_stories{public static class TL_stories_readStories extends TLObject{public long peer;public int max_id;}public static class TL_stories_incrementStoryViews extends TLObject{public long peer;public ArrayList<Integer> id=new ArrayList<>();}}''')
put('org/telegram/messenger/Test.java','''package org.telegram.messenger;import java.util.*;import org.telegram.tgnet.tl.*;
class JgSettingsStore{static Map<Integer,JgSettingsStore> all=new HashMap<>();Map<String,Object> p=new HashMap<>();static JgSettingsStore account(int a){return all.computeIfAbsent(a,k->new JgSettingsStore());}static boolean ghostEnabled(int a,String k){return !JgGhostMode.isBotSession(a)&&account(a).getBoolean(k,false);}boolean getBoolean(String k,boolean d){return (Boolean)p.getOrDefault(k,d);}int getInt(String k,int d){return (Integer)p.getOrDefault(k,d);}void setInt(String k,int v){p.put(k,v);}void setBoolean(String k,boolean v){p.put(k,v);}}
class UserConfig{static long user=10;static UserConfig getInstance(int a){return new UserConfig();}long getClientUserId(){return user;}}
class DialogObject{static long getPeerDialogId(long p){return p;}}
class JgGhostMode{static boolean bot;static boolean isBotSession(int a){return bot;}}
public class Test{static void check(boolean b){if(!b)throw new AssertionError();}public static void main(String[]args){
var r=new TL_stories.TL_stories_readStories();r.peer=77;r.max_id=20;
check(!JgStoryPrivacy.suppress(0,r));JgSettingsStore.account(0).setBoolean(JgStoryPrivacy.HIDDEN,true);check(JgStoryPrivacy.suppress(0,r));
JgSettingsStore.account(0).setBoolean(JgStoryPrivacy.HIDDEN,false);r.max_id=30;check(JgStoryPrivacy.suppress(0,r));r.max_id=19;check(!JgStoryPrivacy.suppress(0,r));r.max_id=30;check(!JgStoryPrivacy.suppress(1,r));
r.peer=88;check(!JgStoryPrivacy.suppress(0,r));
var v=new TL_stories.TL_stories_incrementStoryViews();v.peer=77;v.id.add(50);JgSettingsStore.account(0).setBoolean(JgStoryPrivacy.HIDDEN,true);check(JgStoryPrivacy.suppress(0,v));JgSettingsStore.account(0).setBoolean(JgStoryPrivacy.HIDDEN,false);check(JgStoryPrivacy.suppress(0,v));v.peer=88;check(!JgStoryPrivacy.suppress(0,v));
UserConfig.user=11;r.peer=77;check(!JgStoryPrivacy.suppress(0,r));JgGhostMode.bot=true;JgSettingsStore.account(0).setBoolean(JgStoryPrivacy.HIDDEN,true);check(!JgStoryPrivacy.suppress(0,r));
System.out.println("PASS actual policy: cumulative markers, toggle OFF, pinned counters, author/account/session isolation and bot exclusion");}}
''')
subprocess.run(['javac','-d',str(d)]+[str(p) for p in d.rglob('*.java')],check=True);subprocess.run(['java','-cp',str(d),'org.telegram.messenger.Test'],check=True)
