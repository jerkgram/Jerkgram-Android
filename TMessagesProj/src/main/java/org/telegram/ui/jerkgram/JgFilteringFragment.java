package org.telegram.ui.jerkgram;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.EditText;
import org.telegram.messenger.*;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.ActionBar.*;
import org.telegram.ui.Components.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

public class JgFilteringFragment extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {
    private UniversalRecyclerView list;
    private final ArrayList<String> rows=new ArrayList<>();
    private String query="";
    private final boolean chatsOnly;
    public JgFilteringFragment() { this(false); }
    public JgFilteringFragment(boolean chatsOnly) { this.chatsOnly = chatsOnly; }
    @Override public boolean onFragmentCreate(){
        super.onFragmentCreate();
        NotificationCenter.getGlobalInstance().addObserver(this,NotificationCenter.jgFilteringChanged);
        JgFiltering.load(currentAccount);return true;
    }
    @Override public void onFragmentDestroy(){NotificationCenter.getGlobalInstance().removeObserver(this,NotificationCenter.jgFilteringChanged);super.onFragmentDestroy();}
    @Override public void didReceivedNotification(int id,int account,Object... args){if(args.length>0&&(Integer)args[0]==currentAccount&&list!=null)list.adapter.update(true);}
    @Override public View createView(Context context){
        actionBar.setTitle(LocaleController.getString(chatsOnly ? R.string.JgFilterChats : R.string.JgFilterTitle));actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick(){@Override public void onItemClick(int id){if(id==-1)finishFragment();}});
        FrameLayout root=new FrameLayout(context);list=new UniversalRecyclerView(this,this::fill,this::click,null);
        root.addView(list,LayoutHelper.createFrame(-1,-1));JgGlass.install(this,root,list);return fragmentView=root;
    }
    private void fill(ArrayList<UItem> items,UniversalAdapter adapter){
        items.add(UItem.asSwitch(1,LocaleController.getString(R.string.JgFilterEnabled)).setChecked(JgFiltering.policy(currentAccount).enabled));
        CharSequence info = LocaleController.getString(R.string.JgFilterInfo);
        if (JgAppearance.enabled()) {
            android.text.SpannableString caption = new android.text.SpannableString(info);
            caption.setSpan(new android.text.style.ForegroundColorSpan(JgGlass.secondaryText(getResourceProvider())),
                    0, caption.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            info = caption;
        }
        items.add(UItem.asShadow(info));
        if (!chatsOnly) items.add(UItem.asSettingsCell(2,R.drawable.msg_add,LocaleController.getString(R.string.JgFilterAddUser)));
        items.add(UItem.asSettingsCell(3,R.drawable.msg_add,LocaleController.getString(R.string.JgFilterAddChat)));
        items.add(UItem.asSettingsCell(4,R.drawable.msg_search,LocaleController.getString(R.string.Search)));
        if (chatsOnly) items.add(UItem.asSettingsCell(6, R.drawable.msg_block, LocaleController.getString(R.string.JgRestoreHiddenChats)));
        else {
            items.add(UItem.asSettingsCell(5, R.drawable.msg_block, LocaleController.getString(R.string.JgFilterChats)));
            items.add(UItem.asSettingsCell(7, R.drawable.msg_retry, LocaleController.getString(R.string.JgFilterRestoreAll)));
        }
        rows.clear();ArrayList<String> rules=new ArrayList<>(JgFiltering.policy(currentAccount).rules);Collections.sort(rules);
        String search = query.toLowerCase(Locale.ROOT);
        for(char kind:new char[]{'G','C','L','E'}){
            if (chatsOnly && kind != 'C') continue;
            boolean headerAdded = false;
            for(String rule:rules){
                if(rule.charAt(0)!=kind)continue;
                String[] parts=rule.split("\\|");String label=name(parts[parts.length-1]);
                if(parts.length==3)label+=" · "+name(parts[1]);
                if (!search.isEmpty() && !(label+" "+rule).toLowerCase(Locale.ROOT).contains(search)) continue;
                if (!headerAdded) {
                    items.add(UItem.asHeader(LocaleController.getString(kind == 'G' ? R.string.JgFilterUsers
                            : kind == 'C' ? R.string.JgFilterChats
                            : kind == 'L' ? R.string.JgFilterInChat : R.string.JgFilterExceptions)));
                    headerAdded = true;
                }
                items.add(UItem.asSettingsCell(100+rows.size(),R.drawable.msg_block,label));rows.add(rule);
            }
        }
    }
    private String name(String key){
        try{long id=Long.parseLong(key.substring(1));
            if(key.charAt(0)=='u'){TLRPC.User u=getMessagesController().getUser(id);if(u!=null)return UserObject.getUserName(u);}
            else {TLRPC.Chat c=getMessagesController().getChat(id);if(c!=null)return c.title;}
        }catch(Exception ignored){}return key;
    }
    private void click(UItem item,View view,int position,float x,float y){
        if(item.id==5){JgFilteringFragment hidden=new JgFilteringFragment(true);hidden.setCurrentAccount(currentAccount);presentFragment(hidden);return;}
        if(item.id==7){JgFiltering.restoreAll(currentAccount);return;}
        if(item.id==6){JgFiltering.restoreChats(currentAccount);return;}
        if(item.id==1){JgFiltering.enabled(currentAccount,!JgFiltering.policy(currentAccount).enabled);return;}
        if(item.id==2||item.id==3){pick(item.id==3);return;}
        if(item.id==4){EditText input=new EditText(getParentActivity());input.setSingleLine(true);input.setText(query);
            showDialog(new AlertDialog.Builder(getParentActivity()).setTitle(LocaleController.getString(R.string.Search)).setView(input)
                .setPositiveButton(LocaleController.getString(R.string.Search),(d,w)->{query=input.getText().toString();list.adapter.update(true);})
                .setNegativeButton(LocaleController.getString(R.string.Cancel),null).create());return;}
        int index=item.id-100;if(index<0||index>=rows.size())return;
        String rule=rows.get(index);String[] p=rule.split("\\|");
        ArrayList<CharSequence> actions=new ArrayList<>();actions.add(LocaleController.getString(R.string.JgFilterShow));
        if(p[0].equals("C"))actions.add(LocaleController.getString(R.string.Open));
        if(p[0].equals("G")){actions.add(LocaleController.getString(R.string.JgFilterInChat));actions.add(LocaleController.getString(R.string.JgFilterExceptions));}
        showDialog(new AlertDialog.Builder(getParentActivity()).setItems(actions.toArray(new CharSequence[0]),(d,w)->{
            if(w==0)JgFiltering.change(currentAccount,rule,false);
            else if(p[0].equals("C"))openChat(p[1]);
            else pickScope(p[1],w==2);
        }).create());
    }
    private void openChat(String key){
        long id=Long.parseLong(key.substring(1));Bundle args=new Bundle();args.putLong(key.charAt(0)=='u'?"user_id":"chat_id",id);ChatActivity chat=new ChatActivity(args);chat.setCurrentAccount(currentAccount);presentFragment(chat);
    }
    private void pick(boolean chat){
        Bundle args=new Bundle();args.putBoolean("onlySelect",true);args.putBoolean("jgFilterPicker",true);args.putInt("dialogsType",chat?DialogsActivity.DIALOGS_TYPE_GROUPS_ONLY:DialogsActivity.DIALOGS_TYPE_USERS_ONLY);
        // Both groups and broadcast channels are offered by the general picker.
        if(chat)args.putInt("dialogsType",DialogsActivity.DIALOGS_TYPE_DEFAULT);
        DialogsActivity picker=new DialogsActivity(args);picker.setCurrentAccount(currentAccount);
        picker.setDelegate((fragment,dids,message,param,notify,date,repeat,topics)->{
            if(dids.isEmpty())return false;long did=dids.get(0).dialogId;
            if(chat&&!JgFiltering.canHideDialog(currentAccount,did))return false;
            String peer=JgFiltering.dialog(currentAccount,did);
            if(JgFiltering.canHidePeer(currentAccount,peer))JgFiltering.change(currentAccount,(chat?"C|":"G|")+peer,true);
            fragment.finishFragment();return true;
        });presentFragment(picker);
    }
    private void pickScope(String peer,boolean exception){
        Bundle args=new Bundle();args.putBoolean("onlySelect",true);args.putBoolean("jgFilterPicker",true);
        DialogsActivity picker=new DialogsActivity(args);picker.setCurrentAccount(currentAccount);
        picker.setDelegate((fragment,dids,message,param,notify,date,repeat,topics)->{
            if(dids.isEmpty()||dids.get(0).dialogId>=0)return false;
            JgFiltering.change(currentAccount,(exception?"E|":"L|")+JgFiltering.dialog(currentAccount,dids.get(0).dialogId)+"|"+peer,true);
            fragment.finishFragment();return true;
        });presentFragment(picker);
    }
    public static void showActions(BaseFragment owner,int account,String peer,long did,boolean chat){
        if(peer.isEmpty())return;
        JgFilterRules policy=JgFiltering.policy(account);
        String global=(chat?"C|":"G|")+peer;
        String scope=JgFiltering.dialog(account,did);
        ArrayList<CharSequence> labels=new ArrayList<>();ArrayList<String> keys=new ArrayList<>();
        labels.add(LocaleController.getString(policy.rules.contains(global)?R.string.JgFilterShow:R.string.JgFilterHide));keys.add(global);
        if(!chat&&did<0){
            String local="L|"+scope+"|"+peer,exception="E|"+scope+"|"+peer;
            labels.add(LocaleController.getString(policy.rules.contains(local)?R.string.JgFilterRemoveLocal:R.string.JgFilterInChat));keys.add(local);
            labels.add(LocaleController.getString(policy.rules.contains(exception)?R.string.JgFilterRemoveException:R.string.JgFilterExceptions));keys.add(exception);
        }
        owner.showDialog(new AlertDialog.Builder(owner.getParentActivity()).setTitle(LocaleController.getString(R.string.JgFilterTitle))
            .setItems(labels.toArray(new CharSequence[0]),(d,w)->JgFiltering.change(account,keys.get(w),!policy.rules.contains(keys.get(w)))).create());
    }
}
