package com.termux.app.clipboard;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.*;
import com.termux.app.TermuxActivity;
import com.termux.terminal.TerminalSession;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Pano's card picker, using Kitty's own clipboard snapshots instead of a global service. */
public final class KittyClipboardHistoryPicker {
    private final TermuxActivity activity;
    private boolean opening;
    private Dialog dialog;
    public KittyClipboardHistoryPicker(TermuxActivity activity) { this.activity=activity; }
    public void dismiss() { if(dialog!=null)dialog.dismiss(); }
    public void open(TerminalSession session) {
        if(opening || dialog!=null && dialog.isShowing() || session==null || !session.isRunning())return;
        opening=true;
        KittyClipboardHistory history=KittyClipboardHistory.get(activity);
        ClipData current=null;
        try {current=((ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE)).getPrimaryClip();}
        catch(SecurityException ignored) {}
        final ClipData snapshot=current;
        KittyClipboardHistory.IO.execute(()->{
            try {history.record(snapshot);}catch(Exception ignored){}
            List<KittyClipboardHistory.Entry> entries=history.entries();
            activity.runOnUiThread(()->{
                opening=false;
                if(activity.isFinishing() || activity.isDestroyed() || !activity.isVisible() || activity.getCurrentSession()!=session)return;
                Panel panel=new Panel(session,history,entries);
                dialog=new Dialog(activity);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
                dialog.setContentView(panel.build());
                dialog.setOnKeyListener((d,code,event)->panel.handleKey(event));
                dialog.setOnDismissListener(d->{panel.generation++;dialog=null;});
                Window window=dialog.getWindow();
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
                window.setDimAmount(0.18f);
                dialog.show();
                int available=android.os.Build.VERSION.SDK_INT>=30 ? activity.getWindowManager().getCurrentWindowMetrics().getBounds().width()
                    : activity.getResources().getDisplayMetrics().widthPixels;
                window.setLayout(Math.max(1,Math.min(available-PanoUi.dp(activity,32),PanoUi.dp(activity,1500))),WindowManager.LayoutParams.WRAP_CONTENT);
                window.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            });
        });
    }
    private final class Panel {
        final TerminalSession session;
        final KittyClipboardHistory history;
        List<KittyClipboardHistory.Entry> all,items=new ArrayList<>();
        final List<View> cardViews=new ArrayList<>();
        final Map<String,TextView> filterButtons=new LinkedHashMap<>();
        LinearLayout cards;
        HorizontalScrollView scroll;
        EditText search;
        TextView status,pause,favouritesButton,more;
        String type="all";
        boolean favourites;
        int selected,limit=80,generation;
        Panel(TerminalSession session,KittyClipboardHistory history,List<KittyClipboardHistory.Entry> all) {
            this.session=session;this.history=history;this.all=all;
        }
        void close(){if(dialog!=null)dialog.dismiss();}
        View build() {
            LinearLayout root=PanoUi.column(activity);
            root.setPadding(dp(18),dp(14),dp(18),dp(14));
            root.setBackground(PanoUi.background(Color.rgb(24,27,37),Color.rgb(54,63,84)));
            LinearLayout header=PanoUi.row(activity);
            header.addView(PanoUi.text(activity,"Clipboard",22,PanoUi.TEXT),new LinearLayout.LayoutParams(0,-2,1));
            pause=PanoUi.button(activity,"Pause",()->{history.setPaused(!history.paused());refresh();});
            header.addView(pause);
            header.addView(PanoUi.button(activity,"Screenshot",()->{close();activity.getTerminalView().postDelayed(()->KittyScreenshot.copy(activity),150);}));
            header.addView(PanoUi.button(activity,"Close",this::close));
            PanoUi.add(root,header,48);
            search=new EditText(activity);search.setSingleLine(true);search.setTextSize(16);
            search.setTextColor(PanoUi.TEXT);search.setHintTextColor(PanoUi.MUTED);
            search.setHint("Search text, links and images");search.setShowSoftInputOnFocus(false);
            search.setBackground(PanoUi.background(Color.rgb(38,43,58),0));
            search.setPadding(dp(12),dp(8),dp(12),dp(8));PanoUi.add(root,search,44);
            LinearLayout filters=PanoUi.row(activity);
            for(String filter:new String[]{"all","text","image","link"}) {
                TextView button=PanoUi.button(activity,filter.equals("all")?"All":filter.substring(0,1).toUpperCase(Locale.ROOT)+filter.substring(1),()->{type=filter;selected=0;refresh();});
                filterButtons.put(filter,button);
                LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,-2);params.rightMargin=dp(8);filters.addView(button,params);
            }
            favouritesButton=PanoUi.button(activity,"Favourites",()->{favourites=!favourites;selected=0;refresh();});filters.addView(favouritesButton);
            HorizontalScrollView filterScroll=new HorizontalScrollView(activity);filterScroll.addView(filters);PanoUi.add(root,filterScroll,48);
            scroll=new HorizontalScrollView(activity);cards=PanoUi.row(activity);cards.setGravity(Gravity.TOP);scroll.addView(cards);
            root.addView(scroll,new LinearLayout.LayoutParams(-1,dp(205)));
            LinearLayout footer=PanoUi.row(activity);
            status=PanoUi.text(activity,"",12,PanoUi.MUTED);status.setMaxLines(1);status.setEllipsize(android.text.TextUtils.TruncateAt.END);
            footer.addView(status,new LinearLayout.LayoutParams(0,-2,1));
            more=PanoUi.button(activity,"More",()->{limit+=80;refresh();});footer.addView(more);
            TextView clear=PanoUi.button(activity,"Clear history",()->new AlertDialog.Builder(activity)
                .setMessage("Clear Kitty’s saved clipboard history?").setNegativeButton("Cancel",null)
                .setPositiveButton("Clear",(d,w)->mutate(history::clear)).show());footer.addView(clear);
            root.addView(footer,new LinearLayout.LayoutParams(-1,dp(40)));
            search.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){selected=0;refresh();}
                public void afterTextChanged(Editable s){}
            });
            search.requestFocus();refresh();return root;
        }
        int dp(int value){return PanoUi.dp(activity,value);}
        void refresh() {
            int revision=++generation;
            items.clear();cardViews.clear();cards.removeAllViews();
            String query=search.getText().toString().toLowerCase(Locale.ROOT);
            for(KittyClipboardHistory.Entry entry:all) {
                String text=(entry.text==null?"":entry.text)+" "+(entry.mime==null?"":entry.mime);
                if((type.equals("all") || type.equals(entry.kind())) && (!favourites || entry.pinned) && text.toLowerCase(Locale.ROOT).contains(query)) {
                    items.add(entry);if(items.size()>=limit)break;
                }
            }
            selected=Math.max(0,Math.min(selected,items.size()-1));
            for(Map.Entry<String,TextView> filter:filterButtons.entrySet()) {
                boolean active=filter.getKey().equals(type);
                filter.getValue().setBackground(PanoUi.background(active?Color.rgb(54,72,112):Color.rgb(43,49,66),active?PanoUi.ACCENT:0));
            }
            favouritesButton.setBackground(PanoUi.background(Color.rgb(43,49,66),favourites?PanoUi.ACCENT:0));
            if(items.isEmpty()) {
                TextView empty=PanoUi.text(activity,history.paused()?"Capture is paused":"Copy something to begin",16,PanoUi.MUTED);
                empty.setPadding(dp(16),dp(50),dp(16),0);cards.addView(empty);
            }
            for(int index=0;index<items.size();index++) {
                KittyClipboardHistory.Entry item=items.get(index);final int position=index;
                LinearLayout card=PanoUi.column(activity);card.setPadding(dp(14),dp(12),dp(14),dp(10));
                LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(dp(250),dp(190));params.rightMargin=dp(12);cards.addView(card,params);
                LinearLayout heading=PanoUi.row(activity);
                heading.addView(PanoUi.text(activity,(item.pinned?"★ ":"")+item.kind().toUpperCase(Locale.ROOT),12,PanoUi.ACCENT),new LinearLayout.LayoutParams(0,-1,1));
                TextView remove=PanoUi.button(activity,"×",()->mutate(()->history.remove(item.id)));
                remove.setTextSize(22);remove.setPadding(0,0,0,0);remove.setContentDescription("Remove clipboard item");
                heading.addView(remove,new LinearLayout.LayoutParams(dp(36),dp(32)));PanoUi.add(card,heading,32);
                if(item.image()) {
                    ImageView image=new ImageView(activity);image.setScaleType(ImageView.ScaleType.FIT_CENTER);card.addView(image,new LinearLayout.LayoutParams(-1,dp(116)));
                    loadImage(item,image,400,revision);
                }else{
                    TextView text=PanoUi.text(activity,item.text==null?item.label():item.text,15,PanoUi.TEXT);
                    text.setMaxLines(6);text.setEllipsize(android.text.TextUtils.TruncateAt.END);card.addView(text,new LinearLayout.LayoutParams(-1,0,1));
                }
                card.setOnClickListener(view->{selected=position;select(item);});
                card.setOnLongClickListener(view->{selected=position;highlight();menu(card,item);return true;});cardViews.add(card);
            }
            pause.setText(history.paused()?"Resume":"Pause");
            more.setVisibility(items.size()>=limit?View.VISIBLE:View.GONE);
            status.setText((history.paused()?"Paused":"Clipboard history")+" · "+items.size()+" shown · ← → navigate · Enter select · Space preview · Ctrl+S pin");
            highlight();
        }
        void loadImage(KittyClipboardHistory.Entry item,ImageView view,int size,int revision) {
            KittyClipboardHistory.IO.execute(()->{
                Bitmap bitmap=scaled(new File(KittyClipboardHistory.directory(activity),item.file),size);
                activity.runOnUiThread(()->{if(revision==generation && dialog!=null && dialog.isShowing())view.setImageBitmap(bitmap);else if(bitmap!=null)bitmap.recycle();});
            });
        }
        void mutate(Runnable action) {
            KittyClipboardHistory.IO.execute(()->{action.run();List<KittyClipboardHistory.Entry> updated=history.entries();
                activity.runOnUiThread(()->{if(dialog!=null && dialog.isShowing()){all=updated;refresh();}});});
        }
        void highlight(){for(int i=0;i<cardViews.size();i++)cardViews.get(i).setBackground(PanoUi.background(Color.rgb(37,42,56),i==selected?PanoUi.ACCENT:0));}
        void move(int amount){if(items.isEmpty())return;selected=Math.max(0,Math.min(items.size()-1,selected+amount));highlight();scroll.smoothScrollTo(cardViews.get(selected).getLeft(),0);}
        void select(KittyClipboardHistory.Entry item) {
            if(!session.isRunning() || activity.getCurrentSession()!=session){close();activity.showToast("Clipboard selection cancelled because the terminal session changed",false);return;}
            try{ClipData clip=item.clip(activity);close();activity.getTermuxTerminalSessionClient().mKittyClipboard.paste(session,clip);}
            catch(Exception error){activity.showToast("Clipboard item is no longer available",false);}
        }
        void menu(View anchor,KittyClipboardHistory.Entry item) {
            PopupMenu menu=new PopupMenu(activity,anchor);
            for(String title:new String[]{"Paste","Preview",item.pinned?"Unpin":"Pin","Delete"})menu.getMenu().add(title);
            menu.setOnMenuItemClickListener(choice->{String title=choice.getTitle().toString();
                if(title.equals("Paste"))select(item);else if(title.equals("Preview"))preview(item);
                else if(title.equals("Delete"))mutate(()->history.remove(item.id));else mutate(()->history.pin(item.id));return true;});menu.show();
        }
        void preview(KittyClipboardHistory.Entry item) {
            AlertDialog.Builder builder=new AlertDialog.Builder(activity).setTitle(item.image()?"Image preview":"Clipboard text").setNegativeButton("Close",null);
            if(item.image()) {
                ImageView image=new ImageView(activity);image.setAdjustViewBounds(true);image.setMaxHeight(dp(600));image.setScaleType(ImageView.ScaleType.FIT_CENTER);builder.setView(image);
                loadImage(item,image,1400,generation);
            }else{
                ScrollView scroll=new ScrollView(activity);TextView text=PanoUi.text(activity,item.text==null?"":item.text,17,Color.DKGRAY);
                text.setTextIsSelectable(true);text.setPadding(dp(16),dp(16),dp(16),dp(16));scroll.addView(text);builder.setView(scroll);
            }
            builder.show();
        }
        boolean handleKey(KeyEvent event) {
            if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
            int code=event.getKeyCode();
            if(code==KeyEvent.KEYCODE_ESCAPE){close();return true;}
            if(code==KeyEvent.KEYCODE_ENTER){if(!items.isEmpty())select(items.get(selected));return true;}
            if(code==KeyEvent.KEYCODE_DPAD_RIGHT && !event.isCtrlPressed()){move(1);return true;}
            if(code==KeyEvent.KEYCODE_DPAD_LEFT && !event.isCtrlPressed()){move(-1);return true;}
            if(code==KeyEvent.KEYCODE_SPACE && search.getText().length()==0 && !items.isEmpty()){preview(items.get(selected));return true;}
            if(event.isCtrlPressed() && !event.isMetaPressed() && code==KeyEvent.KEYCODE_S){if(!items.isEmpty())mutate(()->history.pin(items.get(selected).id));return true;}
            if(code==KeyEvent.KEYCODE_FORWARD_DEL && !items.isEmpty()){mutate(()->history.remove(items.get(selected).id));return true;}
            if(event.isCtrlPressed() && code>=KeyEvent.KEYCODE_1 && code<=KeyEvent.KEYCODE_9){int i=code-KeyEvent.KEYCODE_1;if(i<items.size())select(items.get(i));return true;}
            return false;
        }
    }
    static Bitmap scaled(File file,int size) {
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),options);
        if(options.outWidth<=0 || options.outHeight<=0)return null;
        options.inSampleSize=1;
        while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>size*2)options.inSampleSize*=2;
        options.inJustDecodeBounds=false;
        try{return BitmapFactory.decodeFile(file.getPath(),options);}catch(OutOfMemoryError error){return null;}
    }
}
