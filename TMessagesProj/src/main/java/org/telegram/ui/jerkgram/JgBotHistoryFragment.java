package org.telegram.ui.jerkgram;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import org.telegram.messenger.*;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.ActionBar.*;
import org.telegram.ui.Components.*;
import java.util.ArrayList;

// JG: explicitly known local bot dialogs; never presented as a full server directory.
public class JgBotHistoryFragment extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {
    private UniversalRecyclerView list;
    private final ArrayList<JgBotHistory.Entry> rows=new ArrayList<>();
    private String query="";
    private int filter, generation;
    private boolean more, busy;
    private final Runnable refresh=()->load(true);
    @Override public boolean onFragmentCreate(){super.onFragmentCreate();getNotificationCenter().addObserver(this,NotificationCenter.dialogsNeedReload);return true;}
    @Override public void onFragmentDestroy(){getNotificationCenter().removeObserver(this,NotificationCenter.dialogsNeedReload);AndroidUtilities.cancelRunOnUIThread(refresh);generation++;super.onFragmentDestroy();}
    @Override public void didReceivedNotification(int id,int account,Object...args){AndroidUtilities.cancelRunOnUIThread(refresh);AndroidUtilities.runOnUIThread(refresh,300);}
    @Override public View createView(Context context){
        actionBar.setTitle(LocaleController.getString(R.string.JgBotKnownDialogs));actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick(){@Override public void onItemClick(int id){if(id==-1)finishFragment();}});
        FrameLayout root=new FrameLayout(context);list=new UniversalRecyclerView(this,this::fill,this::click,null);root.addView(list,LayoutHelper.createFrame(-1,-1));JgGlass.install(this,root,list);fragmentView=root;
        JgBotHistory.ensure(currentAccount,()->{if(!isFinished)load(true);});return root;
    }
    private void load(boolean reset){
        if(list==null||isFinished)return;
        if(busy&&!reset)return;
        if(reset)rows.clear();busy=true;int token=++generation;
        JgBotHistory.list(currentAccount,query,filter,rows.size(),page->{if(isFinished||token!=generation)return;busy=false;more=page.size()==100;rows.addAll(page);list.adapter.update(false);});
    }
    private void fill(ArrayList<UItem> items,UniversalAdapter adapter){
        items.add(UItem.asShadow(LocaleController.getString(R.string.JgBotHistoryNotice)));
        items.add(UItem.asSettingsCell(1,R.drawable.msg_search,LocaleController.getString(R.string.Search)));
        items.add(UItem.asSettingsCell(2,R.drawable.msg_list,LocaleController.getString(R.string.JgBotDialogFilter)));
        items.add(UItem.asSettingsCell(3,R.drawable.msg_retry,LocaleController.getString(R.string.JgBotRefresh)));
        items.add(UItem.asSettingsCell(4,R.drawable.msg_download,LocaleController.getString(R.string.JgBotImport)));
        items.add(UItem.asShadow(LocaleController.getString(R.string.JgBotImportHelp)));
        if(rows.isEmpty())items.add(UItem.asShadow(LocaleController.getString(busy?R.string.Loading:R.string.JgBotHistoryEmpty)));
        for(int i=0;i<rows.size();i++){
            JgBotHistory.Entry e=rows.get(i);
            if(e.object!=null)items.add(UItem.asProfileCell(e.object).setId(100+i).withUsername(true));
            else items.add(UItem.asSettingsCell(100+i,e.name,"ID: "+e.peer));
            String preview=e.preview.length()>160?e.preview.substring(0,160)+"…":e.preview;
            items.add(UItem.asSettingsCell(100+i,preview,"ID: "+e.peer+" · "+LocaleController.formatDateChat(e.date)));
        }
        if(more)items.add(UItem.asSettingsCell(5,R.drawable.msg_download,LocaleController.getString(R.string.JgArchiveLoadMore)));
    }
    private void click(UItem item,View view,int position,float x,float y){
        if(item.id==1){EditText input=new EditText(getParentActivity());input.setSingleLine(true);input.setText(query);showDialog(new AlertDialog.Builder(getParentActivity()).setTitle(LocaleController.getString(R.string.Search)).setView(input).setPositiveButton(LocaleController.getString(R.string.Search),(d,w)->{query=input.getText().toString().trim();load(true);}).setNegativeButton(LocaleController.getString(R.string.Cancel),null).create());return;}
        if(item.id==2){showDialog(new AlertDialog.Builder(getParentActivity()).setItems(new CharSequence[]{LocaleController.getString(R.string.JgBotFilterAll),LocaleController.getString(R.string.JgBotFilterPrivate),LocaleController.getString(R.string.JgBotFilterGroups)},(d,w)->{filter=w;load(true);}).create());return;}
        if(item.id==3){JgBotHistory.reset(currentAccount);JgBotHistory.ensure(currentAccount,()->{load(true);getMessagesController().loadDialogs(0,0,100,true);});return;}
        if(item.id==4){Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.setType("*/*");intent.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(intent,705);return;}
        if(item.id==5){load(false);return;}
        int index=item.id-100;if(index<0||index>=rows.size())return;
        JgBotHistory.Entry row=rows.get(index);
        // A delivered update may have reached the journal before native peer resolution.
        JgBotHistory.openDialog(currentAccount,row.peer,()->{
            if(isFinished)return;
            Bundle args=new Bundle();args.putLong(row.peer>0?"user_id":"chat_id",Math.abs(row.peer));ChatActivity chat=new ChatActivity(args);chat.setCurrentAccount(currentAccount);presentFragment(chat);
        });
    }
    @Override public void onActivityResultFragment(int request,int result,Intent data){
        super.onActivityResultFragment(request,result,data);
        if(request!=705||result!=Activity.RESULT_OK||data==null||data.getData()==null)return;
        JgBotHistory.importFile(currentAccount,data.getData(),message->{if(isFinished)return;showDialog(new AlertDialog.Builder(getParentActivity()).setTitle(LocaleController.getString(R.string.JgBotImport)).setMessage(message).setPositiveButton(LocaleController.getString(R.string.OK),null).create());load(true);getMessagesController().loadDialogs(0,0,100,true);});
    }
}
