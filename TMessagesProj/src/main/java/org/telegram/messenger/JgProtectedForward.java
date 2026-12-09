package org.telegram.messenger;

import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import android.widget.Toast;

// JG: protected sources never enter server-side forwardMessages; native sender receives fresh uploads.
public final class JgProtectedForward {
    private static final int[] preparing = new int[UserConfig.MAX_ACCOUNT_COUNT]; // UI, <=2 batches/account
    public interface Callback { void run(boolean sent); }
    public static boolean intercept(int account,ArrayList<MessageObject> messages,long peer,boolean withoutAuthor,
            boolean hideCaption,boolean notify,int date,int repeat,MessageObject top,long stars,long mono,
            MessageSuggestionParams suggestion) {
        boolean protectedSource=false;
        for(MessageObject o:messages)protectedSource|=JgProtectedContent.localForward(o);
        if(!protectedSource)return false;
        send(account,messages,peer,withoutAuthor,hideCaption,notify,date,repeat,top,stars,mono,suggestion,
                sent -> {if(!sent)Toast.makeText(ApplicationLoader.applicationContext,LocaleController.getString(R.string.JgProtectedUnavailable),Toast.LENGTH_LONG).show();});
        return true;
    }
    public static void send(int account,ArrayList<MessageObject> messages,long peer,boolean withoutAuthor,
            boolean hideCaption,boolean notify,int date,int repeat,MessageObject top,long stars,long mono,
            MessageSuggestionParams suggestion,Callback callback) {
        if(messages==null||messages.isEmpty()||messages.size()>100||preparing[account]>=2
                ||!allowedSources(account,messages)){callback.run(false);return;}
        Batch b=new Batch();b.account=account;b.user=UserConfig.getInstance(account).getClientUserId();b.peer=peer;
        b.noAuthor=withoutAuthor||JgSettingsStore.account(account).getBoolean(JgSettingsStore.Keys.PROTECTED_NO_AUTHOR,false);
        b.hideCaption=hideCaption;b.notify=notify;b.date=date;b.repeat=repeat;b.top=top;b.stars=stars;b.mono=mono;b.suggestion=suggestion;b.callback=callback;
        try {
            for(MessageObject original:messages){
                if(original.currentAccount!=account||original.messageOwner==null||original.contentNeverLoaded||original.messageOwner.action!=null)
                    throw new IllegalArgumentException("Unsupported source");
                MessageObject copy=new MessageObject(account,cloneMessage(original.messageOwner),false,false);
                copy.messageOwner.dialog_id=original.getDialogId();copy.messageOwner.attachPath=original.messageOwner.attachPath;
                b.sources.add(original);b.objects.add(copy);b.files.add(null);
            }
        }catch(Exception error){FileLog.e(error);callback.run(false);return;}
        preparing[account]++;b.next(0);
    }
    // JG: mixed selections must retain permission for every protected source.
    private static boolean allowedSources(int account,ArrayList<MessageObject> messages) {
        for(MessageObject object:messages) {
            if(object==null || object.currentAccount!=account)return false;
            if((JgProtectedContent.protectedMessage(object) || JgProtectedContent.ephemeral(object.messageOwner))
                && !JgProtectedContent.enabled(object,JgSettingsStore.Keys.PROTECTED_FORWARD))return false;
        }
        return true;
    }
    static TLRPC.Message cloneMessage(TLRPC.Message message) {
        SerializedData out=new SerializedData();SerializedData in=null;
        try{message.serializeToStream(out);in=new SerializedData(out.toByteArray());return TLRPC.Message.TLdeserialize(in,in.readInt32(true),true);}
        finally{out.cleanup();if(in!=null)in.cleanup();}
    }
    private static final class Batch {
        int account,date,repeat;long user,peer,stars,mono;boolean noAuthor,hideCaption,notify;
        MessageObject top;MessageSuggestionParams suggestion;Callback callback;
        ArrayList<MessageObject> sources=new ArrayList<>();ArrayList<MessageObject> objects=new ArrayList<>();ArrayList<File> files=new ArrayList<>();
        boolean current(){return user!=0&&user==UserConfig.getInstance(account).getClientUserId()
                &&allowedSources(account,sources);}
        void finish(boolean sent){preparing[account]--;if(!sent)for(File f:files)if(f!=null)JgProtectedResources.QUEUE.postRunnable(f::delete);callback.run(sent);}
        void next(int index){
            if(!current()){finish(false);return;}
            if(index==objects.size()){dispatch();return;}
            // Keep the live history owner attached to FileLoader/FileRefController. The detached
            // copy is only mutated after a complete local original has been staged.
            MessageObject source=sources.get(index);
            TLRPC.MessageMedia m=MessageObject.getMedia(source.messageOwner);
            if(m==null||m instanceof TLRPC.TL_messageMediaEmpty||m instanceof TLRPC.TL_messageMediaWebPage){next(index+1);return;}
            // JG: secret/deleted contacts and locations are native payloads, not files.
            if(m instanceof TLRPC.TL_messageMediaContact || m instanceof TLRPC.TL_messageMediaGeo
                    || m instanceof TLRPC.TL_messageMediaVenue){next(index+1);return;}
            if(m.photo==null&&m.document==null){finish(false);return;}
            JgProtectedResources.acquire(source,JgSettingsStore.Keys.PROTECTED_FORWARD,(file,error)->{
                if(file==null||!current()){finish(false);return;}
                // JG: native original-photo upload accepts only its account-scoped reply staging
                // directory. A protected private path otherwise falls back to a nonexistent cache file.
                JgProtectedResources.QUEUE.postRunnable(() -> {
                    File upload=null;
                    try {
                        File dir=new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE),"jg_reply_a"+account);
                        if(!dir.isDirectory()&&!dir.mkdirs())throw new java.io.IOException("No upload staging");
                        upload=new File(dir,java.util.UUID.randomUUID()+"_"+file.getName());
                        JgMediaReplyFiles.copy(file,upload);
                    }catch(Exception copyError){FileLog.e(copyError);if(upload!=null)upload.delete();upload=null;}
                    finally{file.delete();}
                    File ready=upload;
                    AndroidUtilities.runOnUIThread(() -> {
                        if(ready==null||!current()){
                            if(ready!=null)JgProtectedResources.QUEUE.postRunnable(ready::delete);
                            finish(false);return;
                        }
                        files.set(index,ready);next(index+1);
                    });
                });
            });
        }
        void dispatch(){
            ArrayList<SendMessagesHelper.SendMessageParams> outgoing=new ArrayList<>();
            HashMap<String,Long> groups=new HashMap<>();HashMap<Long,Integer> last=new HashMap<>();
            try{
                for(int i=0;i<objects.size();i++){
                    MessageObject object=objects.get(i);TLRPC.Message message=object.messageOwner;File file=files.get(i);
                    String text=hideCaption?"":message.message==null?"":message.message;
                    ArrayList<TLRPC.MessageEntity> entities=hideCaption||message.entities==null
                            ?new ArrayList<>():new ArrayList<>(message.entities);
                    String author=noAuthor?"":author(account,message);
                    TLRPC.Document document=MessageObject.getDocument(message);
                    boolean nativeCard=message.media instanceof TLRPC.TL_messageMediaContact
                            ||message.media instanceof TLRPC.TL_messageMediaGeo||message.media instanceof TLRPC.TL_messageMediaVenue;
                    boolean separate=!author.isEmpty()&&(nativeCard||file!=null&&(MessageObject.isVoiceDocument(document)
                            ||MessageObject.isRoundVideoDocument(document)||object.isSticker()||object.isAnimatedSticker()));
                    if(separate){outgoing.add(SendMessagesHelper.SendMessageParams.of(author,peer,null,top,null,false,null,null,null,notify,date,repeat,null,false));}
                    else if(!author.isEmpty()){
                        String prefix=author+"\n";for(TLRPC.MessageEntity entity:entities)entity.offset+=prefix.length();text=prefix+text;
                    }
                    HashMap<String,String> params=new HashMap<>();
                    if(file!=null&&object.getGroupId()!=0){
                        String key=object.getDialogId()+":"+object.getGroupId();Long group=groups.get(key);
                        if(group==null){group=Utilities.random.nextLong();if(group==0)group=1L;groups.put(key,group);}
                        params.put("groupId",Long.toString(group));last.put(group,outgoing.size());
                    }
                    SendMessagesHelper.SendMessageParams send;
                    if(message.media instanceof TLRPC.TL_messageMediaContact){
                        TLRPC.MessageMedia contact=message.media;
                        if(contact.phone_number==null||contact.phone_number.isEmpty())throw new IllegalArgumentException("Missing contact number");
                        TLRPC.TL_user user=new TLRPC.TL_user();user.id=contact.user_id;
                        user.first_name=contact.first_name;user.last_name=contact.last_name;user.phone=contact.phone_number;
                        if(contact.vcard!=null&&contact.vcard.startsWith("BEGIN:VCARD")){
                            TLRPC.RestrictionReason vcard=new TLRPC.RestrictionReason();vcard.text=contact.vcard;
                            vcard.platform="";vcard.reason="";user.restriction_reason.add(vcard);
                        }
                        send=SendMessagesHelper.SendMessageParams.of(user,peer,null,top,null,params,notify,date,repeat);
                    }else if(message.media instanceof TLRPC.TL_messageMediaGeo||message.media instanceof TLRPC.TL_messageMediaVenue){
                        send=SendMessagesHelper.SendMessageParams.of(message.media,peer,null,top,null,params,notify,date,repeat);
                    }else if(file==null){send=SendMessagesHelper.SendMessageParams.of(text,peer,null,top,null,true,entities,null,params,notify,date,repeat,null,false);}
                    else if(message.media.photo!=null){
                        TLRPC.PhotoSize original=JgProtectedResources.largest(message);
                        TLRPC.TL_photo photo=new TLRPC.TL_photo();photo.file_reference=new byte[0];photo.date=ConnectionsManagerTime.current(account);
                        TLRPC.TL_photoSize size=new TLRPC.TL_photoSize();size.type="x";size.w=original.w;size.h=original.h;
                        size.size=(int)Math.min(Integer.MAX_VALUE,file.length());size.location=new TLRPC.TL_fileLocationToBeDeprecated();
                        size.location.volume_id=-Math.max(1,Utilities.random.nextLong()&Long.MAX_VALUE);size.location.local_id=0;photo.sizes.add(size);
                        params.put("jg_original_photo_v1","1");
                        send=SendMessagesHelper.SendMessageParams.of(photo,file.getPath(),peer,null,top,text,entities,null,params,notify,date,repeat,0,null,false,message.media.spoiler);
                    }else{
                        // JG: secret media uses TL_documentEncrypted; copy into a fresh upload descriptor.
                        TLRPC.TL_document fresh = new TLRPC.TL_document();
                        fresh.mime_type = document.mime_type; fresh.size = file.length();
                        fresh.date = document.date; fresh.attributes.addAll(document.attributes);
                        fresh.id=0;fresh.access_hash=0;fresh.file_reference=new byte[0];fresh.dc_id=0;fresh.key=null;fresh.iv=null;
                        fresh.thumbs.clear();fresh.video_thumbs.clear();fresh.flags&=~3;
                        send=SendMessagesHelper.SendMessageParams.of(fresh,null,file.getPath(),peer,null,top,text,entities,null,params,notify,date,repeat,0,null,null,false,message.media.spoiler);
                    }
                    send.payStars=stars;send.monoForumPeer=mono;send.suggestionParams=suggestion;outgoing.add(send);
                }
                for(Integer index:last.values())outgoing.get(index).params.put("final","1");
                if(!current()){finish(false);return;}
                for(SendMessagesHelper.SendMessageParams send:outgoing)SendMessagesHelper.getInstance(account).sendMessage(send);
                finish(true); // Native pending rows now own file paths and retry/ACK lifecycle.
            }catch(Exception error){FileLog.e(error);finish(false);}
        }
    }
    private static final class ConnectionsManagerTime {static int current(int a){return org.telegram.tgnet.ConnectionsManager.getInstance(a).getCurrentTime();}}
    private static String author(int account,TLRPC.Message message){
        long id=MessageObject.getFromChatId(message);
        if(message.fwd_from!=null){
            if(message.fwd_from.from_id!=null)id=MessageObject.getPeerId(message.fwd_from.from_id);
            else if(message.fwd_from.from_name!=null&&!message.fwd_from.from_name.isEmpty())return message.fwd_from.from_name;
        }
        MessagesController controller=MessagesController.getInstance(account);
        TLRPC.User user=id>0?controller.getUser(id):null;TLRPC.Chat chat=id<0?controller.getChat(-id):null;
        String name=user!=null?UserObject.getUserName(user):chat!=null?chat.title:null;
        return name==null||name.isEmpty()?LocaleController.getString(R.string.JgProtectedUnknownAuthor):name;
    }
    private JgProtectedForward(){}
}
