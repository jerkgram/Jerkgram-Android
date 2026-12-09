"""Production policies/layout + real SQLite SQL. No claim of ML inference or device tests."""
from pathlib import Path
import tempfile, subprocess, re, sqlite3
root=Path(__file__).resolve().parents[2]
java=root/'TMessagesProj/src/main/java/org/telegram/messenger'
with tempfile.TemporaryDirectory() as temp:
 folder=Path(temp); files=[]
 def write(name,text):
  p=folder/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(text);files.append(str(p))
 kinds=['Url','Email','Mention','MentionName','CustomEmoji','Code','Pre','Hashtag','Phone','BankCard','Cashtag','BotCommand','Bold','Italic','TextUrl']
 write('org/telegram/tgnet/TLRPC.java','package org.telegram.tgnet; import java.util.*; public class TLRPC { public static class MessageEntity { public int offset,length; public String url; public long document_id; } public static class TL_textWithEntities {public String text; public ArrayList<MessageEntity> entities=new ArrayList<>();}'+''.join('public static class TL_messageEntity'+k+' extends MessageEntity {}' for k in kinds)+'}')
 write('org/telegram/messenger/JgSettingsStore.java','''package org.telegram.messenger;import java.util.*;
public class JgSettingsStore { static JgSettingsStore[] stores={new JgSettingsStore(),new JgSettingsStore()};Map<String,Object> data=new HashMap<>();
public static JgSettingsStore account(int a){return stores[a];}
public boolean getBoolean(String k,boolean d){return (Boolean)data.getOrDefault(k,d);}public long getLong(String k,long d){return (Long)data.getOrDefault(k,d);}public int getInt(String k,int d){return (Integer)data.getOrDefault(k,d);}}
''')
 write('org/telegram/messenger/UserConfig.java','''package org.telegram.messenger;public class UserConfig{static UserConfig[] users={new UserConfig(),new UserConfig()};long id;public static UserConfig getInstance(int a){return users[a];}public long getClientUserId(){return id;}}
''')
 for name in ['JgTranslationChunks','JgTranslationLayout','JgDownloadPolicy','JgLocalPremium']:
  files.append(str(java/(name+'.java')))
 write('org/telegram/messenger/Check.java',r'''package org.telegram.messenger;
import java.util.*;import org.telegram.tgnet.TLRPC;
public class Check {
static void check(boolean value){if(!value)throw new AssertionError();}
static <T extends TLRPC.MessageEntity> T add(TLRPC.TL_textWithEntities source,T entity,String part){entity.offset=source.text.indexOf(part);entity.length=part.length();source.entities.add(entity);return entity;}
public static void main(String[]args)throws Exception{
 TLRPC.TL_textWithEntities source=new TLRPC.TL_textWithEntities();source.text="Hi 😀 https://x.test @user\n  bold text";
 var bold=add(source,new TLRPC.TL_messageEntityBold(),"Hi");
 var emoji=add(source,new TLRPC.TL_messageEntityCustomEmoji(),"😀");emoji.document_id=123;
 var url=add(source,new TLRPC.TL_messageEntityUrl(),"https://x.test");
 var mention=add(source,new TLRPC.TL_messageEntityMention(),"@user");
 var link=add(source,new TLRPC.TL_messageEntityTextUrl(),"bold text");link.url="https://destination.test";
 ArrayList<String> sent=new ArrayList<>();
 var result=JgTranslationLayout.apply(source,text->{sent.add(text);return "["+text.toUpperCase(Locale.ROOT)+"]";});
 check(result.text.equals("[HI] 😀 https://x.test @user\n  [BOLD TEXT]"));
 check(sent.equals(Arrays.asList("Hi","bold text")));
 check(result.text.substring(bold.offset,bold.offset+bold.length).equals("[HI]"));
 check(result.text.substring(url.offset,url.offset+url.length).equals("https://x.test"));
 check(emoji.document_id==123&&emoji.length==2&&link.url.equals("https://destination.test"));
 check(result.text.substring(link.offset,link.offset+link.length).equals("[BOLD TEXT]"));
 for(var e:result.entities)check(e.offset>=0&&e.offset+e.length<=result.text.length());
 String longText="a".repeat(999)+"😀"+"b".repeat(9000);
 var cuts=JgTranslationChunks.boundaries(longText,new int[]{999,1000,1001,-1,Integer.MAX_VALUE});
 check(cuts.get(0)==0&&cuts.get(cuts.size()-1)==longText.length());
 for(int i=1;i<cuts.size();i++){int at=cuts.get(i);check(at>cuts.get(i-1));check(at==longText.length()||!(Character.isHighSurrogate(longText.charAt(at-1))&&Character.isLowSurrogate(longText.charAt(at))));}
 TLRPC.TL_textWithEntities literals=new TLRPC.TL_textWithEntities();literals.text="123 👍";
 check(!JgTranslationLayout.hasTranslatableText(literals));
 literals.text="https://x.test";add(literals,new TLRPC.TL_messageEntityUrl(),literals.text);
 check(!JgTranslationLayout.hasTranslatableText(literals));
 TLRPC.TL_textWithEntities failed=new TLRPC.TL_textWithEntities();failed.text="hello";
 try{JgTranslationLayout.apply(failed,text->null);throw new AssertionError("null accepted");}catch(IllegalStateException expected){}
 for(int mode=-1;mode<=3;mode++)for(int stock:new int[]{1,4,8,16,32,64})for(boolean wifi:new boolean[]{false,true})for(boolean slow:new boolean[]{false,true}){
  check(JgDownloadPolicy.requests(mode,stock,wifi,slow,false)==stock);
  int n=JgDownloadPolicy.requests(mode,stock,wifi,slow,true);check(n>0&&n<=Math.max(stock,32));
  if(mode==0||mode==-1||mode==3)check(n==stock);
  if((mode==1||mode==2)&&slow)check(n<=2);
  if(mode==2&&!wifi&&!slow)check(n==stock);
 }
 check(JgDownloadPolicy.requests(1,8,true,false,true,128*1024)==12);
 check(JgDownloadPolicy.requests(1,16,false,false,true,128*1024)==24);
 check(JgDownloadPolicy.requests(1,32,true,false,true,512*1024)==32); // preserve native Premium budget
 check(JgDownloadPolicy.requests(1,4,true,false,true,1024*1024)==4); // no extra memory beyond ceiling
 check(JgDownloadPolicy.requests(2,8,false,false,true,128*1024)==8);
 check(JgDownloadPolicy.requests(1,16,true,true,true,128*1024)==2);
 check(JgLocalPremium.downloadMode(0)==1); // unset mode works without the Local Premium master
 JgSettingsStore.account(0).data.put(JgLocalPremium.DOWNLOAD,0);check(JgLocalPremium.downloadMode(0)==0);
 JgSettingsStore.account(0).data.put(JgLocalPremium.DOWNLOAD,2);check(JgLocalPremium.downloadMode(0)==2);
 check(JgLocalPremium.downloadMode(1)==1); // per-account settings remain isolated
 UserConfig.getInstance(0).id=11;UserConfig.getInstance(1).id=22;
 var settings=JgSettingsStore.account(0);settings.data.put(JgLocalPremium.MASTER,true);settings.data.put(JgLocalPremium.TRANSLATE,true);
 check(!JgLocalPremium.translate(0));settings.data.put(JgLocalPremium.OWNER,11L);check(JgLocalPremium.translate(0));check(!JgLocalPremium.translate(1));
 String first=JgLocalPremium.dialogKey(0,-5,"state");UserConfig.getInstance(0).id=33;check(!JgLocalPremium.translate(0));check(!first.equals(JgLocalPremium.dialogKey(0,-5,"state")));
 UserConfig.getInstance(0).id=11;check(JgLocalPremium.translate(0));settings.data.put(JgLocalPremium.MASTER,false);check(!JgLocalPremium.translate(0));
 System.out.println("PASS production layout/policy: UTF-16/long text, entities/links/literal emoji, failed result, bounded adaptive requests, account and login isolation");
}}
''')
 subprocess.run(['javac','-d',str(folder),*files],check=True)
 subprocess.run(['java','-cp',str(folder),'org.telegram.messenger.Check'],check=True)
 engine=(java/'JgLocalTranslator.java').read_text()
 schema=re.search(r'db.execSQL\("(CREATE TABLE IF NOT EXISTS translations[^"\n]+)"\)',engine)[1]
 prune=re.search(r'db.execSQL\("(DELETE FROM translations WHERE key[^"\n]+)"\)',engine)[1]
 insert=re.search(r'db.execSQL\("(INSERT OR REPLACE INTO translations[^"\n]+)"',engine)[1]
 for account in range(2):
  path=folder/f'cache{account}.db';db=sqlite3.connect(path);db.execute(schema)
  for i in range(300):db.execute(insert,(str(i),f'{account}:translated entities {i}'.encode(),i))
  db.execute(prune);db.commit();db.close();db=sqlite3.connect(path)
  assert db.execute('SELECT count(*) FROM translations').fetchone()[0]==256
  assert db.execute('SELECT data FROM translations WHERE key=?',('299',)).fetchone()[0]==f'{account}:translated entities 299'.encode()
  db.execute('DELETE FROM translations');db.commit();assert db.execute('SELECT count(*) FROM translations').fetchone()[0]==0;db.close()
 print('PASS production cache SQL: bounded 256 rows, persisted results, exact cache key, account files, explicit clear')
 assert 'getNoBackupFilesDir()' in engine and 'new ArrayBlockingQueue<>(64)' in engine
 assert 'sendRequest(' not in engine and 'HttpURLConnection' not in engine
 assert 'translator.close()' in engine and 'identifier.close()' in engine
 assert 'generation[account] == epoch' in engine and 'getClientUserId()' in engine
 controller=(java/'TranslateController.java').read_text()
 assert 'JgLocalTranslator.translateMany(currentAccount, req.text' in controller
 assert 'JgLocalTranslator.translate(currentAccount, pendingTranslation1.messageTexts' in controller
 settings=(root/'TMessagesProj/src/main/java/org/telegram/ui/jerkgram/JgLocalPremiumFragment.java').read_text()
 assert 'UserConfig.selectedAccount' not in settings
 print('PASS source wiring: local provider without MTProto/HTTP, bounded worker, client cleanup, poll/message routes, account settings')

alert=(root/'TMessagesProj/src/main/java/org/telegram/ui/Components/TranslateAlert2.java').read_text()
button=(root/'TMessagesProj/src/main/java/org/telegram/ui/Components/TranslateButton.java').read_text()
assert 'currentAccount = account;' in alert
assert 'JgLocalPremium.translate(currentAccount) || chat != null' in button
assert 'JgLocalProvider' in button and 'TranslateLanguage.fromLanguageTag' in button
transfer=(java/'FileLoadOperation.java').read_text()
assert 'streamListeners != null && !streamListeners.isEmpty()' in transfer
assert '!forceSmallChunk && !jgStreaming && !isStory && !isPreloadVideoOperation' in transfer
print('PASS UI/transfer source guards: requesting account, local language menu/provider attribution, live streaming exclusion')
