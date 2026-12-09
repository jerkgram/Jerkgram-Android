#!/usr/bin/env python3
# JG: exercise the production FileLoader cancellation boundary against joined/manual/preload ownership.
import pathlib, tempfile, subprocess
root=pathlib.Path(__file__).resolve().parents[2]
s=(root/'TMessagesProj/src/main/java/org/telegram/messenger/FileLoader.java').read_text()
start=s.index('    void cancelJgDeletedDownload(');brace=s.index('{',start);depth=1;end=brace+1
while depth:
 depth+=(s[end]=='{')-(s[end]=='}');end+=1
method=s[start:end]
d=pathlib.Path(tempfile.mkdtemp(prefix='jg-recovery-cancel-'))
(d/'Test.java').write_text('''import java.util.concurrent.ConcurrentHashMap;class FileLoadOperation {Object parentObject;int priority;int cancels;FileLoadOperation(Object p,int n){parentObject=p;priority=n;}int getPriority(){return priority;}FileLoadOperation getQueue(){return this;}void cancel(FileLoadOperation o){cancels++;}}class FileLoader {ConcurrentHashMap<String,FileLoadOperation> loadOperationPaths=new ConcurrentHashMap<>();ConcurrentHashMap<String,Object> loadOperationPathsUI=new ConcurrentHashMap<>();static class Queue {void postRunnable(Runnable r){r.run();}}Queue fileLoaderQueue=new Queue();'''+method+'''}public class Test {public static void main(String[] args){FileLoader l=new FileLoader();Object recovery=new Object(),user=new Object();FileLoadOperation regular=new FileLoadOperation(user,0);l.loadOperationPaths.put("regular",regular);l.loadOperationPathsUI.put("regular",regular);l.cancelJgDeletedDownload("regular",recovery);if(regular.cancels!=0||!l.loadOperationPathsUI.containsKey("regular"))throw new AssertionError();FileLoadOperation promoted=new FileLoadOperation(recovery,1);l.loadOperationPaths.put("manual",promoted);l.loadOperationPathsUI.put("manual",promoted);l.cancelJgDeletedDownload("manual",recovery);if(promoted.cancels!=0)throw new AssertionError();FileLoadOperation own=new FileLoadOperation(recovery,0);l.loadOperationPaths.put("own",own);l.loadOperationPathsUI.put("own",own);l.cancelJgDeletedDownload("own",recovery);if(own.cancels!=1||l.loadOperationPaths.containsKey("own")||l.loadOperationPathsUI.containsKey("own"))throw new AssertionError();l.cancelJgDeletedDownload("own",recovery);if(own.cancels!=1)throw new AssertionError();System.out.println("PASS: production native cancel — own operation only; regular/joined/manual priority owners protected, duplicate/missing harmless");}}''')
subprocess.run(['javac',str(d/'Test.java')],check=True)
subprocess.run(['java','-cp',str(d),'Test'],check=True)
assert 'if (JgDeletedMediaDownload.isRecoveryParent(parentObject)) operation.parentObject = parentObject;' in s
