package org.telegram.ui.jerkgram;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import org.telegram.messenger.*;
import org.telegram.ui.ActionBar.*;
import org.telegram.ui.Components.*;
import java.util.ArrayList;

public class JgStorySettingsFragment extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {
    private UniversalRecyclerView list;
    private final ArrayList<JgStoryArchive.Entry> rows=new ArrayList<>();
    private int offset;
    private boolean visible, loading, dirty, progressPending;
    private int generation;
    private final java.util.HashSet<String> downloads = new java.util.HashSet<>();
    private final Runnable progress = () -> {
        progressPending = false;
        if (visible && list != null) list.adapter.update(false);
    };

    @Override public void onResume() {
        super.onResume();
        if (visible) return;
        visible = true;
        getNotificationCenter().addObserver(this, NotificationCenter.jgStoryArchiveChanged);
        getNotificationCenter().addObserver(this, NotificationCenter.fileLoadProgressChanged);
        reload();
    }

    @Override public void onPause() {
        stopObserving();
        super.onPause();
    }

    @Override public void onFragmentDestroy() {
        stopObserving();
        rows.clear();
        super.onFragmentDestroy();
    }

    private void stopObserving() {
        if (!visible) return;
        visible = loading = dirty = progressPending = false;
        generation++;
        AndroidUtilities.cancelRunOnUIThread(progress);
        getNotificationCenter().removeObserver(this, NotificationCenter.jgStoryArchiveChanged);
        getNotificationCenter().removeObserver(this, NotificationCenter.fileLoadProgressChanged);
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (!visible || account != currentAccount) return;
        if (id == NotificationCenter.jgStoryArchiveChanged) reload();
        if (id == NotificationCenter.fileLoadProgressChanged && !progressPending
                && args.length > 0 && downloads.contains(args[0])) {
            progressPending = true;
            AndroidUtilities.runOnUIThread(progress, 250);
        }
    }

    @Override public View createView(Context context){
        actionBar.setTitle(LocaleController.getString(R.string.Jg_SectionMediaStories));actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick(){@Override public void onItemClick(int id){if(id==-1)finishFragment();}});
        FrameLayout root=new FrameLayout(context);list=new UniversalRecyclerView(this,this::fill,this::click,null);
        root.addView(list,LayoutHelper.createFrame(-1,-1));JgGlass.install(this,root,list);fragmentView=root;return root;
    }
    private void reload() {
        if (!visible) return;
        if (loading) { dirty = true; return; }
        loading = true;
        int page = offset, token = generation;
        java.lang.ref.WeakReference<JgStorySettingsFragment> owner = new java.lang.ref.WeakReference<>(this);
        JgStoryArchive.list(currentAccount, page, result -> {
            JgStorySettingsFragment screen = owner.get();
            if (screen == null || !screen.visible || screen.generation != token) return;
            screen.loading = false;
            if (page == screen.offset) {
                screen.rows.clear();
                screen.rows.addAll(result);
                if (screen.list != null) screen.list.adapter.update(true);
            }
            if (screen.dirty) { screen.dirty = false; screen.reload(); }
        });
    }
    private void fill(ArrayList<UItem> items,UniversalAdapter adapter){
        downloads.clear();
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
            if((e.state==0||e.state==2) && e.story.media != null){
                org.telegram.tgnet.TLObject media=e.story.media.document;
                if(media==null&&e.story.media.photo!=null)media=FileLoader.getClosestPhotoSizeWithSize(e.story.media.photo.sizes,Integer.MAX_VALUE);
                String filename = media == null ? null : FileLoader.getAttachFileName(media);
                if (filename != null) downloads.add(filename);
                Float value = filename == null ? null : ImageLoader.getInstance().getFileProgress(filename);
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
            if(which==3)showDialog(new AlertDialog.Builder(getParentActivity()).setMessage(LocaleController.getString(R.string.JgStoryDeleteConfirm)).setPositiveButton(LocaleController.getString(R.string.Delete),(d,w)->{JgStoryArchive.cancel(currentAccount,e,true);}).setNegativeButton(LocaleController.getString(R.string.Cancel),null).create());
        });showDialog(b.create());
    }
}
