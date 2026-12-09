from pathlib import Path
import tempfile, subprocess
root=Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgReceivedMedia.java').read_text()
a=s.index('    private static final class BudgetFile');b=s.rfind('\n}')
with tempfile.TemporaryDirectory() as temp:
 p=Path(temp)
 java='''import java.io.*; import java.util.*;
public class BudgetCheck {
static class FileLog { static void e(String s) { throw new AssertionError(s); }}
'''+s[a:b]+'''
static File file(File dir,String name,int size,long date)throws Exception{
 File f=new File(dir,name);try(FileOutputStream o=new FileOutputStream(f)){o.write(new byte[size]);}
 if(!f.setLastModified(date))throw new AssertionError();return f;
}
public static void main(String[]args)throws Exception{
 File dir=new File(args[0]);
 File old=file(dir,"received_-50_12_100",60,1000);
 File newest=file(dir,"received_-51_12_100",60,2000);
 File partial=file(dir,"received_-50_13_101.part",20,3000);
 File other=file(dir,"native-unrelated",99,500);
 if(enforceBudget(dir,100)!=60||old.exists()||!newest.exists()||partial.exists()||!other.exists())throw new AssertionError();
 if(enforceBudget(dir,100)!=60)throw new AssertionError("repeat eviction");
 if(enforceBudget(dir,0)!=0||newest.exists()||!other.exists())throw new AssertionError("zero budget");
 System.out.println("PASS production media eviction: bounds, oldest receipt, partial cleanup, repeated sweep, unrelated files preserved");
}}
'''
 (p/'BudgetCheck.java').write_text(java)
 subprocess.run(['javac',str(p/'BudgetCheck.java')],check=True)
 data=p/'data';data.mkdir()
 subprocess.run(['java','-cp',str(p),'BudgetCheck',str(data)],check=True)
assert 'pending.incrementAndGet() > 64' in s
assert 'found.width < width || found.height < height' in s
assert 'generation != store.getMediaGeneration()' in s
assert 'stamp=? AND data=?' in s
assert 'loadFile(' not in s
print('PASS source guards: bounded pending copies, original dimensions, clear/account generation, exact media revision, no network downloads')

store=(root/'TMessagesProj/src/main/java/org/telegram/messenger/JgDeletedMessagesStore.java').read_text()
start=store.index('    private void enforceMediaBudget(')
end=store.index('    private void deleteMediaFiles(',start)
assert 'long total = JgReceivedMedia.enforceBudget' in store[start:end]
assert store.count('JgReceivedMedia.enforceBudget')==1
