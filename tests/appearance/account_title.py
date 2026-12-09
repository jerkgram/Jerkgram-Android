"""Run the actual title binding through cold initialization and title-view replacement."""
from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/ui/DialogsActivity.java').read_text()
a=s.index('    private void updateJgAccountTitle() {');b=s.index('\n    private org.telegram.',a)
method=s[a:b]
d=Path(tempfile.mkdtemp(prefix='jg-title-'))
(d/'TitleTest.java').write_text('''
class TLRPC {static class User {String first_name,last_name; User(String n){first_name=n;last_name="";}}}
class TextUtils {static boolean isEmpty(String s){return s==null||s.isEmpty();}}
class ContactsController {static String formatName(String a,String b){return (a+" "+b).trim();}}
class R {static class string {static int Jg_Settings=1;}}
public class TitleTest {
boolean home=true; Object statusDrawable;
static class Bar {String title="Telegram",base,overlay; void setTitleKeepingOverlay(String s,Object icon){base=s;if(overlay==null)title=s;}}
static class Stories {String title="Telegram";void setAccountTitle(String s){title=s;}}
static class Controller {TLRPC.User user;TLRPC.User getUser(long id){return user;}}
static class Config {TLRPC.User self=new TLRPC.User("Alice");long getClientUserId(){return 100;}TLRPC.User getCurrentUser(){return self;}}
Bar actionBar=new Bar();Stories dialogStoriesCell=new Stories();Controller controller=new Controller();Config config=new Config();
boolean isJgHomeScreen(){return home;}Controller getMessagesController(){return controller;}Config getUserConfig(){return config;}String getString(int id){return "Jerkgram";}
'''+method+'''
static void check(boolean b){if(!b)throw new AssertionError();}
public static void main(String[]args){var t=new TitleTest();
t.updateJgAccountTitle();check(t.actionBar.title.equals("Alice")&&t.dialogStoriesCell.title.equals("Alice"));
t.statusDrawable=new Object();t.actionBar=new Bar();t.dialogStoriesCell=new Stories();
t.updateJgAccountTitle();check(t.actionBar.title.equals("Alice")&&t.dialogStoriesCell.title.equals("Alice"));
t.actionBar.overlay="Connecting";t.actionBar.title="Connecting";t.controller.user=new TLRPC.User("Bot");
t.updateJgAccountTitle();check(t.actionBar.title.equals("Connecting")&&t.actionBar.base.equals("Bot")&&t.dialogStoriesCell.title.equals("Bot"));
t.actionBar.overlay=null;t.updateJgAccountTitle();check(t.actionBar.title.equals("Bot"));
t.home=false;t.actionBar.title="Archive";t.updateJgAccountTitle();check(t.actionBar.title.equals("Archive"));
t.home=true;t.actionBar=null;t.dialogStoriesCell=new Stories();t.updateJgAccountTitle();check(t.dialogStoriesCell.title.equals("Bot"));
System.out.println("PASS production title binding: no emoji/actionbar required for Stories, recreated views with unchanged name, account rename, connection overlay, archive guard");}}
''')
subprocess.run(['javac','-d',str(d),str(d/'TitleTest.java')],check=True)
subprocess.run(['java','-cp',str(d),'TitleTest'],check=True)
