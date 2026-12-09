"""Host execution of upstream production routing methods with account/model test doubles.
Not an Android, network, model-inference or database integration test.
"""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / 'TMessagesProj/src/main/java/org/telegram'

def method(path, signature):
    source = (JAVA / path).read_text()
    start = source.index(signature)
    opening = source.index('{', start)
    depth = 1
    end = opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    text = source[start:end]
    for prefix in ('org.telegram.messenger.', 'org.telegram.ui.Dictation.'):
        text = text.replace(prefix, '')
    return text

controller = method('messenger/MessagesController.java', 'public boolean speechToTextAllowed()')
asr = '\n'.join(method('ui/Dictation/DictationAsr.java', sig) for sig in (
    'public static boolean isAllowed(', 'public static boolean fitsLocalTranscription(',
    'public static boolean isLocalTranscriptionAvailable(', 'public static boolean isLocalTranscription('))
button = '\n'.join(method('ui/Components/TranscribeButton.java', sig) for sig in (
    'public static boolean useLocal(', 'public static boolean isSecret('))
code = r'''
public class RoutingTest {
 static int checks;
 static void check(boolean value) { checks++; if (!value) throw new AssertionError("check " + checks); }
 static class Value {String value;String get(){return value;}}
 static class Config {Value speechToText=new Value();}
 static class UserConfig {
  static UserConfig[] users={new UserConfig(),new UserConfig()};boolean premium;
  static boolean isValidAccount(int account){return account>=0 && account<users.length;}
  static UserConfig getInstance(int a){return users[a];}boolean isPremium(){return premium;}
 }
 static class MessagesController {
  static MessagesController[] accounts={new MessagesController(0),new MessagesController(1)};
  final int account;final Config config=new Config();MessagesController(int a){account=a;}
  static MessagesController getInstance(int a){return accounts[a];}
  UserConfig getUserConfig(){return UserConfig.getInstance(account);}
  CONTROLLER
 }
 static class DictationModels {static boolean models;static boolean hasModels(){return models;}}
 static class Prefs {boolean local; boolean getBoolean(String key,boolean fallback){return local;}}
 static class DictationAsr {
  static final long LOCAL_TRANSCRIPTION_MAX_BYTES=300L*1024*1024;
  static Prefs settings=new Prefs();static Prefs prefs(){return settings;}
  ASR
 }
 static class DialogObject {static boolean isEncryptedDialog(long did){return did<0;}}
 static class MessageObject {
  int currentAccount;boolean voice=true;double duration=12;long did=1;
  boolean isVoice(){return voice;}long getDialogId(){return did;}double getDuration(){return duration;}
 }
 BUTTON
 public static void main(String[] args) {
  MessageObject m=new MessageObject();
  for(String flag:new String[]{null,"disabled","unknown","premium","enabled"}) {
   MessagesController.getInstance(0).config.speechToText.value=flag;
   for(boolean premium:new boolean[]{false,true}) {
    UserConfig.users[0].premium=premium;
    check(MessagesController.getInstance(0).speechToTextAllowed()==("enabled".equals(flag)||premium&&"premium".equals(flag)));
    for(boolean models:new boolean[]{false,true}) {
     DictationModels.models=models;
     DictationAsr.settings.local=true;
     check(useLocal(m)==(models&&("enabled".equals(flag)||premium&&"premium".equals(flag))));
    }
   }
  }
  MessagesController.getInstance(0).config.speechToText.value="enabled";
  DictationModels.models=true;UserConfig.users[0].premium=false;DictationAsr.settings.local=false;
  check(useLocal(m)); // Non-Premium uses local even without the Premium preference.
  UserConfig.users[0].premium=true;check(!useLocal(m));
  DictationAsr.settings.local=true;check(useLocal(m));
  m.currentAccount=1;MessagesController.getInstance(1).config.speechToText.value="disabled";check(!useLocal(m));
  m.currentAccount=0;check(useLocal(m));
  m.did=-1;DictationAsr.settings.local=false;check(useLocal(m));
  MessagesController.getInstance(0).config.speechToText.value="disabled";check(!useLocal(m));
  MessagesController.getInstance(0).config.speechToText.value="enabled";DictationModels.models=false;check(!useLocal(m));
  DictationModels.models=true;m.voice=false;check(!useLocal(m));m.voice=true;
  m.duration=DictationAsr.LOCAL_TRANSCRIPTION_MAX_BYTES/(16000.0*4);check(!useLocal(m));
  m.duration-=1;check(useLocal(m));
  check(!useLocal(null));check(!DictationAsr.isAllowed(-1));check(!DictationAsr.isAllowed(2));
  System.out.println("PASS "+checks+" production routing assertions: server flags, real Premium, absent models, account isolation, secret chat, voice type and size limit");
 }
}
'''.replace('CONTROLLER', controller).replace('ASR', asr).replace('BUTTON', button)
with tempfile.TemporaryDirectory() as tmp:
    source = Path(tmp) / 'RoutingTest.java'
    source.write_text(code)
    subprocess.run(['javac', str(source)], check=True)
    subprocess.run(['java', '-cp', tmp, 'RoutingTest'], check=True)

# Integration wiring checks only, not a substitute for inference or restart on device.
button_source = (JAVA/'ui/Components/TranscribeButton.java').read_text()
models = (JAVA/'ui/Dictation/DictationModels.java').read_text()
assert 'JgLocalSpeech' not in button_source
assert 'TL_messages_getTranscriptionModels' in models and 'req.version = DictationAsr.version()' in models
assert 'DictationAsr.transcribeFile(' in button_source
assert 'voiceTranscriptionLocal = true' in button_source
assert 'updateMessageVoiceTranscription(dialogId, messageObject.getId(), text, owner)' in button_source
storage = method('messenger/MessagesStorage.java', 'public void updateMessageVoiceTranscription(long dialogId, int messageId, String text, TLRPC.Message')
for token in ('storageQueue.postRunnable', 'UPDATE messages_v2 SET custom_params', 'WHERE mid = ? AND uid = ?',
              'voiceTranscriptionLocal = saveFromMessage.voiceTranscriptionLocal',
              'voiceTranscriptionWords = saveFromMessage.voiceTranscriptionWords'):
    assert token in storage, token
print('PASS source wiring guards: server model request, local decoder and account/dialog/message-scoped persistence; runtime NOT VERIFIED')
