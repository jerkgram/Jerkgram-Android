"""Exercise production network lifecycle with JNI doubles, not a server/device test."""
from pathlib import Path
import subprocess, tempfile
root=Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/tgnet/ConnectionsManager.java').read_text()
def method(marker):
    start=s.index(marker); end=s.index('{',start)+1; depth=1
    while depth:
        depth+=(s[end]=='{')-(s[end]=='}'); end+=1
    return s[start:end]
w=Path(tempfile.mkdtemp(prefix='jg-account-network-'))
(w/'Test.java').write_text('''
public class Test {
static class UserConfig {static UserConfig[] all={new UserConfig(),new UserConfig(),new UserConfig()};boolean active;
static UserConfig getInstance(int a){return all[a];}boolean isClientActivated(){return active;}}
static class BuildVars {static boolean LOGS_ENABLED=false;}static class FileLog {static void d(String s){}}
static class Contacts {void checkContacts(){}}Contacts getContactsController(){return new Contacts();}
static int[] resumes=new int[3],pauses=new int[3];
static void native_resumeNetwork(int a,boolean partial){if(partial)throw new AssertionError();resumes[a]++;}
static void native_pauseNetwork(int a){pauses[a]++;}static void native_setUserId(int a,long id){}
int currentAccount,appResumeCount;boolean appPaused=true;long lastPauseTime;
Test(int a){currentAccount=a;}
''' + method('    public void setAppPaused(') + method('    public void setUserId(') + '''
static void check(boolean v){if(!v)throw new AssertionError();}
public static void main(String[] args){
UserConfig.all[0].active=UserConfig.all[2].active=true;
Test a=new Test(0),b=new Test(2),empty=new Test(1);
a.setAppPaused(false,false);a.setAppPaused(true,false);b.setAppPaused(false,false);
check(a.appPaused&&a.appResumeCount==0&&!b.appPaused&&b.appResumeCount==1);
check(pauses[0]==0&&resumes[0]==2);
for(int i=0;i<100;i++){a.setAppPaused(true,true);b.setAppPaused(true,true);}
check(a.appResumeCount==0&&b.appResumeCount==1&&pauses[0]==0&&pauses[2]==0);
b.setAppPaused(true,false);check(b.appPaused&&b.appResumeCount==0&&pauses[2]==0);
empty.setAppPaused(true,false);check(pauses[1]==1&&resumes[1]==0);
int before=resumes[1];empty.setUserId(123);check(resumes[1]==before+1);
UserConfig.all[2].active=false;b.setAppPaused(true,true);check(pauses[2]==1);
System.out.println("PASS: account switching/screen-off retain authenticated update streams; UI pause counts, empty slots, login and logout remain scoped");}}
''')
# Startup must also resume accounts that never became selected. Check the actual init tail.
init=s[s.index('        native_init('):s.index('    public static void setLangCode')]
assert 'if (userId != 0) native_resumeNetwork(currentAccount, false);' in init
subprocess.run(['javac',str(w/'Test.java')],check=True)
subprocess.run(['java','-cp',str(w),'Test'],check=True)
