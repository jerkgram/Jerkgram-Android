from pathlib import Path
import tempfile, subprocess, os
root=Path(__file__).resolve().parents[2]
main=root/'TMessagesProj/src/main/java/org/telegram/messenger/analytics/AnalyticsDiagnostics.java'
debug=root/'TMessagesProj/src/debug/java/org/telegram/messenger/analytics/AnalyticsDebugLog.java'
with tempfile.TemporaryDirectory() as tmp:
    tmp=Path(tmp)
    log=tmp/'Log.java'
    log.write_text('package android.util; public class Log { public static String output=""; public static int d(String tag,String line){output+=tag+" "+line+"\\n";return 0;} }')
    test=tmp/'DiagnosticsTest.java'
    test.write_text('''import org.telegram.messenger.analytics.*;
public class DiagnosticsTest {
 public static void main(String[] args) {
  AnalyticsDiagnostics.emit("before", "silent");
  if(!android.util.Log.output.isEmpty())throw new AssertionError();
  AnalyticsDiagnostics.installDebug();
  AnalyticsDiagnostics.emit("startup", "enabled=false contractVerified=false");
  String id="550e8400-e29b-41d4-a716-446655440000";
  AnalyticsDiagnostics.payload(("{\\"installationId\\":\\""+id+"\\",\\"events\\":[{\\"eventId\\":\\""+id+"\\"}]}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
  AnalyticsDiagnostics.emit("response", "status=400 {\\"installationId\\":\\"arbitrary-id\\",\\"token\\":\\"private-value\\"}");
  AnalyticsDiagnostics.error("network",new java.net.SocketTimeoutException("timeout "+id));
  String out=android.util.Log.output;
  if(out.contains(id)||out.contains("arbitrary-id")||out.contains("private-value"))throw new AssertionError(out);
  for(String expected:new String[]{"JGAnalytics","enabled=false","contractVerified=false","status=400","SocketTimeoutException","<masked>"})
   if(!out.contains(expected))throw new AssertionError(expected);
  if(AnalyticsDebugLog.sanitize("x".repeat(10000)).length()>8210)throw new AssertionError();
  if(AnalyticsDebugLog.sanitize("one\\ntwo").contains("\\n"))throw new AssertionError();
  System.out.println("PASS debug logging: startup, masked UUIDs/fields, HTTP body, exception, bounded output");
 }
}''')
    subprocess.run(['javac','-d',str(tmp),str(main),str(debug),str(log),str(test)],check=True)
    subprocess.run(['java','-cp',str(tmp),'DiagnosticsTest'],check=True)
    release=tmp/'release'; release.mkdir()
    subprocess.run(['javac','-d',str(release),str(main)],check=True)
    assert not (release/'org/telegram/messenger/analytics/AnalyticsDebugLog.class').exists()
    release_test=tmp/'ReleaseTest.java'
    release_test.write_text('import org.telegram.messenger.analytics.*; public class ReleaseTest {public static void main(String[] a){AnalyticsDiagnostics.installDebug();AnalyticsDiagnostics.emit("release","must-not-log");}}')
    subprocess.run(['javac','-cp',str(release),'-d',str(release),str(release_test)],check=True)
    result=subprocess.run(['java','-cp',str(release),'ReleaseTest'],check=True,capture_output=True,text=True,env={k:v for k,v in os.environ.items() if k!='JAVA_TOOL_OPTIONS'})
    assert result.stdout=='' and result.stderr==''
print('PASS non-debug source compilation excludes Logcat backend and produces no logging (APK packaging not tested)')
