"""Execute the production single-send ACK branch with controlled TL owners.
Proves scheduled -> delivered classification, not device/SQLite integration.
"""
from pathlib import Path
import subprocess, tempfile
root = Path(__file__).resolve().parents[2]
src = (root/'TMessagesProj/src/main/java/org/telegram/messenger/SendMessagesHelper.java').read_text()
start = src.rfind('if (update instanceof TL_update.TL_updateNewMessage) {', 0, src.index('// JG: server may deliver a near-due scheduled send immediately.'))
end = src.index('} else if (update instanceof TL_update.TL_updateNewEphemeralMessage)', start)
branch = src[start:end] + '}'
code = '''import java.util.*;
public class AckTest {
 static class TLRPC { static class Message { Object action; int id=123; } }
 static class TL_update { static class TL_updateNewMessage { TLRPC.Message message=new TLRPC.Message(); int pts=1,pts_count=1; } }
 static class Queue { void postRunnable(Runnable r) { r.run(); } }
 static class Utilities { static Queue stageQueue=new Queue(); }
 static class Controller { void processNewDifferenceParams(int a,int b,int c,int d) {} }
 static Controller getMessagesController(){return new Controller();}
 static void check(boolean initialScheduled) {
  boolean currentSchedule=initialScheduled;
  TLRPC.Message message=null;
  ArrayList<TLRPC.Message> sentMessages=new ArrayList<>();
  ArrayList<Object> updatesArr=new ArrayList<>(); updatesArr.add(new TL_update.TL_updateNewMessage());
  for(int a=0;a<updatesArr.size();a++) { Object update=updatesArr.get(a);
''' + branch + '''
  }
  if(currentSchedule || message==null || sentMessages.size()!=1 || !updatesArr.isEmpty()) throw new AssertionError();
 }
 public static void main(String[] a){check(true);check(false);System.out.println("PASS production ACK branch: ordinary and near-due scheduled photo use delivered history");}
}
'''
with tempfile.TemporaryDirectory() as tmp:
 p=Path(tmp)/'AckTest.java';p.write_text(code)
 subprocess.run(['javac','-d',tmp,str(p)],check=True)
 subprocess.run(['java','-cp',tmp,'AckTest'],check=True)
