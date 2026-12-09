"""Production bot dialog visibility/persistence with native DB boundary doubled.
Reproduces the MAX_VALUE pagination gate; not a device or live-server test.
"""
from pathlib import Path
import subprocess, tempfile
root=Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/messenger/MessagesController.java').read_text()
compiled=root/'TMessagesProj/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes'
def block(marker):
    a=s.index(marker);i=s.index('{',a)+1;depth=1
    while depth:
        depth+=(s[i]=='{')-(s[i]=='}');i+=1
    return s[a:i]
guard=block('                        if (!jgBotAccount() && maxDate < dialogsLoadedTillDate)')
persist=block('    private void jgPersistBotDialog(')
w=Path(tempfile.mkdtemp(prefix='jg-bot-dialog-'))
(w/'Test.java').write_text('''import org.telegram.tgnet.TLRPC;
public class Test {
boolean bot;int dialogsLoadedTillDate=Integer.MAX_VALUE;Store store=new Store();
boolean jgBotAccount(){return bot;}
static class Store {TLRPC.messages_Dialogs batch;int check;void putDialogs(TLRPC.messages_Dialogs b,int c){batch=b;check=c;}}
Store getMessagesStorage(){return store;}
TLRPC.Peer getPeer(long id){if(id>0){TLRPC.TL_peerUser p=new TLRPC.TL_peerUser();p.user_id=id;return p;}
TLRPC.TL_peerChat p=new TLRPC.TL_peerChat();p.chat_id=-id;return p;}
int visible(int... dates){int count=0;for(int maxDate:dates){
''' + guard + '''
count++;}return count;}
''' + persist + '''
static void check(boolean value){if(!value)throw new AssertionError();}
public static void main(String[] args){Test a=new Test(),b=new Test();
check(a.visible(100,200)==0);a.bot=true;check(a.visible(100,200)==2);
a.dialogsLoadedTillDate=150;check(a.visible(100,200)==2);b.dialogsLoadedTillDate=150;check(b.visible(100,200)==1);
for(long id:new long[]{123,-456}){
TLRPC.TL_dialog dialog=new TLRPC.TL_dialog();dialog.id=id;dialog.top_message=17;dialog.last_message_date=100;dialog.unread_count=2;dialog.read_inbox_max_id=10;
TLRPC.TL_message message=new TLRPC.TL_message();message.id=17;
a.jgPersistBotDialog(dialog,message);TLRPC.Dialog copy=a.store.batch.dialogs.get(0);
check(copy!=dialog&&copy.id==id&&copy.top_message==17&&copy.unread_count==2&&copy.read_inbox_max_id==10);
check(id>0?copy.peer.user_id==id:copy.peer.chat_id==-id);
check(a.store.check==1&&a.store.batch.messages.get(0)==message&&b.store.batch==null);
dialog.top_message=99;check(copy.top_message==17);}
System.out.println("PASS: bot updates bypass unloaded server pagination; normal-account gate preserved; native persistence receives peer/top message/read state, insert-only flag and isolated snapshot");}}
''')
subprocess.run(['javac','-cp',str(compiled),str(w/'Test.java')],check=True)
subprocess.run(['java','-cp',str(w)+':'+str(compiled),'Test'],check=True)
# Confirm wiring, not merely existence of a persistence helper.
update=block('    public boolean updateInterfaceWithMessages(')
assert 'jgPersistBotDialog(dialogFinal, lastMessage.messageOwner)' in update
assert '!jgBotAccount() && !DialogObject.isEncryptedDialog(dialogId)' in update
unknown=block('    protected void loadUnknownDialog(')
assert unknown.index('if (jgBotAccount())') < unknown.index('new TLRPC.TL_messages_getPeerDialogs()')
