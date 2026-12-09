"""Execute production ad preference methods with account/login isolation."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
source = (root / "TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java").read_text()
def method(marker):
    start = source.index(marker)
    pos = source.index("{", start) + 1
    depth = 1
    while depth:
        depth += (source[pos] == "{") - (source[pos] == "}")
        pos += 1
    return source[start:pos]

with tempfile.TemporaryDirectory() as td:
    test = Path(td) / "Test.java"
    test.write_text("""
import java.util.*;
class JgSettingsStore {
 static Map<Integer,JgSettingsStore> accounts=new HashMap<>();
 Map<String,Boolean> prefs=new HashMap<>();
 static JgSettingsStore account(int a){return accounts.computeIfAbsent(a,k->new JgSettingsStore());}
 boolean getBoolean(String k,boolean fallback){return prefs.getOrDefault(k,fallback);}
 void setBoolean(String k,boolean v){prefs.put(k,v);}
}
public class Test {
 int currentAccount; long user=10;
 Map<Long,Object> sponsoredMessages=new HashMap<>();
 Test getUserConfig(){return this;}
 long getClientUserId(){return user;}
""" + method("    public boolean isSponsoredBlockedLocally()") +
method("    public void blockSponsoredLocally()") + method("    public void setSponsoredBlockedLocally(boolean blocked)") + """
 static void check(boolean value){if(!value)throw new AssertionError();}
 public static void main(String[] args){
  Test a=new Test(),b=new Test(); b.currentAccount=1;
  check(a.isSponsoredBlockedLocally() && b.isSponsoredBlockedLocally());
  JgSettingsStore.account(0).setBoolean("Jg_BlockSponsored_10",false);
  check(!a.isSponsoredBlockedLocally() && b.isSponsoredBlockedLocally());
  a.user=20;check(a.isSponsoredBlockedLocally());a.user=10;
  a.sponsoredMessages.put(-1L,new Object());a.blockSponsoredLocally();
  check(a.sponsoredMessages.isEmpty() && a.isSponsoredBlockedLocally());
  Test reopened=new Test();check(reopened.isSponsoredBlockedLocally());
  a.setSponsoredBlockedLocally(false);check(!reopened.isSponsoredBlockedLocally());
  check(b.isSponsoredBlockedLocally());
  System.out.println("PASS production ad policy: default block, account/login isolation, cache invalidation");
 }
}
""")
    subprocess.run(["javac", "-d", td, str(test)], check=True)
    subprocess.run(["java", "-cp", td, "Test"], check=True)

load = method("    public SponsoredMessagesInfo getSponsoredMessages(long dialogId)")
assert load.index("isSponsoredBlockedLocally()") < load.index("sendRequest")
delivery = load.split("AndroidUtilities.runOnUIThread", 1)[1]
assert delivery.index("isSponsoredBlockedLocally()") < delivery.index("infoFinal.messages = result")
chat = (root / "TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java").read_text()
hide = chat.split("private void hideAds()", 1)[1].split("@Override", 1)[0]
assert "PremiumFeatureBottomSheet" not in hide and "disableAds(true)" not in hide
assert "blockSponsoredLocally()" in hide
print("PASS wiring: block before request, reject late response, hide action uses local policy")
