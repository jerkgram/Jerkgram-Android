package org.telegram.ui.jerkgram;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import org.telegram.messenger.*;
import org.telegram.ui.ActionBar.*;
import org.telegram.ui.Components.*;
import java.util.ArrayList;

// JG: paged local archive; external local-file viewing never invokes story read RPCs.
public class JgStorySettingsFragment extends BaseFragment {
    private UniversalRecyclerView list;
    private final ArrayList<JgStoryArchive.Entry> rows=new ArrayList<>();
    private int offset;
    private boolean visible;
    private final Runnable refresh = new Runnable(){public void run(){if(!visible)return;reload();AndroidUtilities.runOnUIThread(this,2000);}};
    @Override public void onResume(){super.onResume();visible=true;AndroidUtilities.cancelRunOnUIThread(refresh);refresh.run();}
    @Override public void onPause(){visible=false;AndroidUtilities.cancelRunOnUIThread(refresh);super.onPause();}

    @Override public View createView(Context context){
        actionBar.setTitle(LocaleController.getString(R.string.Jg_SectionMediaStories));actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick(){@Override public void onItemClick(int id){if(id==-1)finishFragment();}});
        FrameLayout root=new FrameLayout(context);list=new UniversalRecyclerView(this,this::fill,this::click,null);
        root.addView(list,LayoutHelper.createFrame(-1,-1));JgGlass.install(this,root,list);fragmentView=root;reload();return root;
    }
    private void reload(){JgStoryArchive.list(currentAccount,offset,result->{if(isFinished)return;rows.clear();rows.addAll(result);if(list!=null)list.adapter.update(true);});}
    private void fill(ArrayList<UItem> items,UniversalAdapter adapter){
        if(!JgGhostMode.isBotSession(currentAccount))items.add(UItem.asSwitch(1,LocaleController.getString(R.string.JgStoryHidden)).setChecked(JgStoryPrivacy.hidden(currentAccount)));
        items.add(UItem.asSwitch(2,LocaleController.getString(R.string.JgStoryAuto)).setChecked(JgSettingsStore.account(currentAccount).getBoolean(JgStoryArchive.AUTO,false)));
        items.add(UItem.asShadow(LocaleController.getString(R.string.JgStoryPrivacyInfo)));
        items.add(UItem.asSettingsCell(3,R.drawable.msg_retry,LocaleController.getString(R.string.Refresh)));
        if(offset>0)items.add(UItem.asSettingsCell(4,R.drawable.ic_ab_back,LocaleController.getString(R.string.Back)));
        for(int i=0;i<rows.size();i++){
            JgStoryArchive.Entry e=rows.get(i);
            String name=MessagesController.getInstance(currentAccount).getFullName(e.peer);
            if(name==null||name.isEmpty())name=Long.toString(e.peer);
            String progress="";
            if(e.state==0||e.state==2){
                org.telegram.tgnet.TLObject media=e.story.media.document;
                if(media==null&&e.story.media.photo!=null)media=FileLoader.getClosestPhotoSizeWithSize(e.story.media.photo.sizes,Integer.MAX_VALUE);
                Float value=media==null?null:ImageLoader.getInstance().getFileProgress(FileLoader.getAttachFileName(media));
                if(value!=null)progress=" · "+Math.round(value*100)+"%";
            }
            items.add(UItem.asSettingsCell(100+i,R.drawable.msg_media,name+" · "+LocaleController.formatDateChat(e.story.date)+" · "+LocaleController.getString(e.state==1?R.string.JgStoryReady:e.state==2?R.string.JgStoryFailed:e.state==3?R.string.Cancel:R.string.JgStoryQueued)+" · "+AndroidUtilities.formatFileSize(e.bytes)+progress));
        }
        if(rows.size()==50)items.add(UItem.asSettingsCell(5,R.drawable.msg_view_file,LocaleController.getString(R.string.JgEditHistoryOlder)));
    }
    private CharSequence caption(JgStoryArchive.Entry e) {
        android.text.SpannableStringBuilder text=new android.text.SpannableStringBuilder(e.caption);
        org.telegram.tgnet.TLRPC.TL_message message=new org.telegram.tgnet.TLRPC.TL_message();
        message.id=e.id;message.dialog_id=e.peer;message.message=e.caption;message.entities=e.story.entities;
        new MessageObject(currentAccount,message,false,false).addEntitiesToText(text,false,false);
        return text;
    }
    private void click(UItem item,View view,int position,float x,float y){
        if(item.id==1){JgSettingsStore.account(currentAccount).setBoolean(JgStoryPrivacy.HIDDEN,!JgStoryPrivacy.hidden(currentAccount));list.adapter.update(true);return;}
        if(item.id==2){boolean enabled=!JgSettingsStore.account(currentAccount).getBoolean(JgStoryArchive.AUTO,false);JgSettingsStore.account(currentAccount).setBoolean(JgStoryArchive.AUTO,enabled);if(enabled)JgStoryArchive.resume(currentAccount);list.adapter.update(true);return;}
        if(item.id==3){JgStoryArchive.resume(currentAccount);reload();return;}
        if(item.id==4){offset=Math.max(0,offset-50);reload();return;}
        if(item.id==5){offset+=50;reload();return;}
        int index=item.id-100;if(index<0||index>=rows.size())return;
        JgStoryArchive.Entry e=rows.get(index);
        AlertDialog.Builder b=new AlertDialog.Builder(getParentActivity()).setTitle(LocaleController.getString(R.string.Jg_SectionMediaStories)).setMessage(caption(e));
        b.setItems(new CharSequence[]{LocaleController.getString(R.string.Open),LocaleController.getString(R.string.SaveToGallery),LocaleController.getString(R.string.Cancel),LocaleController.getString(R.string.Delete)},(dialog,which)->{
            if(which==0)JgStoryArchive.openLocal(currentAccount,e,getParentActivity());
            if(which==1)JgStoryArchive.capture(currentAccount,e.peer,e.story,true);
            if(which==2)JgStoryArchive.cancel(currentAccount,e,false);
            if(which==3)showDialog(new AlertDialog.Builder(getParentActivity()).setMessage(LocaleController.getString(R.string.JgStoryDeleteConfirm)).setPositiveButton(LocaleController.getString(R.string.Delete),(d,w)->{JgStoryArchive.cancel(currentAccount,e,true);reload();}).setNegativeButton(LocaleController.getString(R.string.Cancel),null).create());
            if(which!=3)reload();
        });showDialog(b.create());
    }
}
