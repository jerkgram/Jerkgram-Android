"""Compile all analytics classes against Android SDK; Utils scheduling owner is a stub.
This checks Android API/type usage, not Gradle integration or device lifecycle.
"""
from pathlib import Path
import subprocess, tempfile, os
root = Path(__file__).resolve().parents[2]
src = root / 'TMessagesProj/src/main/java/org/telegram/messenger/analytics'
android = Path(os.environ['ANDROID_HOME'])/'platforms/android-36/android.jar'
with tempfile.TemporaryDirectory() as tmp:
    stub = Path(tmp)/'Utilities.java'
    stub.write_text('package org.telegram.messenger; public class Utilities { public static Queue globalQueue; public static class Queue { public boolean postRunnable(Runnable r) { return true; } } }')
    subprocess.run(['javac','-cp',str(android),'-d',tmp,str(stub),*map(str,src.glob('*.java'))],check=True)
print('PASS isolated Android SDK compilation; scheduling owner stubbed; not an APK build')
