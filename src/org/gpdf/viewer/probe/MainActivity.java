package org.gpdf.viewer.probe;

import android.app.*;
import android.os.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

public class MainActivity extends Activity {
    private int INK=0xff252932, MUTED=0xff626874, PAPER=0xffffffff, BACK=0xfff1f2f4, ACCENT=0xff385f89;
    private Uri uri; private StripView strip; private LinearLayout root,reader,bar,settingsPanel; private FrameLayout canvas;
    private TextView title; private Glyph fit; private TextView open; private SharedPreferences prefs;
    private FrameLayout menuOverlay;
    private LinearLayout menuSurface;
    private View highlightedMenuRow;
    private boolean menuGestureMoved;
    private float menuDownX,menuDownY;
    private int menuPointerId=-1;
    private int menuLeft,menuTop,menuWidth;
    private Runnable menuHold;
    private ActionMode textMode;
    private FullText.Selection currentSelection;
    private int dp(float a){return Math.round(a*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);prefs=getSharedPreferences("settings",MODE_PRIVATE);
        String theme=prefs.getString("theme","System");boolean dark=theme.equals("Dark")||(theme.equals("System")&&(getResources().getConfiguration().uiMode&48)==32);
        if(dark){setTheme(android.R.style.Theme_Material_NoActionBar);INK=0xffeeeeee;MUTED=0xffaaaaaa;PAPER=0xff202124;BACK=0xff303134;ACCENT=0xffa8c7fa;}
        getWindow().setStatusBarColor(PAPER);getWindow().setNavigationBarColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(dark?0:(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
        prefs=getSharedPreferences("settings",MODE_PRIVATE);
        root=column(); root.setBackgroundColor(PAPER); reader=column();
        root.addView(reader,new LinearLayout.LayoutParams(-1,-1));
        bar=toolbar(); Glyph close=icon("close","Close document",()->finish());
        bar.addView(close,new LinearLayout.LayoutParams(dp(48),dp(48)));
        title=toolbarTitle("G PDF Viewer");
        bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        Glyph menu=icon("more","Menu",()->{});menu.setTooltipText(null);
        menu.setOnClickListener(v->showMenu(v));
        menu.setOnTouchListener(this::handleMenuGesture);
        bar.addView(menu,new LinearLayout.LayoutParams(dp(48),dp(48)));
        reader.addView(bar,new LinearLayout.LayoutParams(-1,dp(56)));
        canvas=new FrameLayout(this);strip=new StripView(this);strip.dark=dark;canvas.addView(strip,new FrameLayout.LayoutParams(-1,-1));
        strip.setSelectionListener(this::selectedText);strip.setSelectionPositionChanged(this::updateSelectionMenu);
        strip.setToolbarToggle(()->{if(uri!=null)bar.setVisibility(bar.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);});
        open=text("Open PDF",16,ACCENT);open.setGravity(Gravity.CENTER);open.setPadding(dp(18),0,dp(18),0);open.setBackground(ripple(0xffe6edf6,12));
        FrameLayout.LayoutParams o=new FrameLayout.LayoutParams(-2,dp(48),Gravity.CENTER);o.topMargin=dp(106);canvas.addView(open,o);open.setOnClickListener(v->pick());
        fit=icon("fit","Fit Page (Beta)",()->strip.fitWidth());fit.setBackground(ripple(PAPER,12));fit.setElevation(dp(3));
        FrameLayout.LayoutParams f=new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.BOTTOM|Gravity.END);f.setMargins(dp(15),0,dp(15),dp(18));canvas.addView(fit,f);
        strip.setZoomChanged(()->fit.invalidate());fit.setVisibility(View.GONE);
        reader.addView(canvas,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        if(b!=null&&b.getString("uri")!=null)open(Uri.parse(b.getString("uri")));else if(Intent.ACTION_VIEW.equals(getIntent().getAction())&&getIntent().getData()!=null)open(getIntent().getData());
    }
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout toolbar(){LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);l.setPadding(dp(4),0,dp(4),0);l.setBackgroundColor(PAPER);l.setElevation(dp(1));return l;}
    private TextView toolbarTitle(String s){TextView t=text(s,17,INK);t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);return t;}
    private TextView text(String s,int size,int color){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);return v;}
    private GradientDrawable shape(int color,float radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private Drawable ripple(int color,float radius){return new RippleDrawable(ColorStateList.valueOf(0x19000000),shape(color,radius),shape(Color.WHITE,radius));}
    private Glyph icon(String name,String desc,Runnable action){Glyph g=new Glyph(name);g.setContentDescription(desc);g.setFocusable(true);g.setBackground(new RippleDrawable(ColorStateList.valueOf(0x26000000),null,new InsetDrawable(shape(Color.WHITE,24),dp(4))));g.setTooltipText(desc);g.setOnClickListener(v->{v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);action.run();});return g;}
    private class Glyph extends View {
        final String type;final Paint p=new Paint(3);
        Glyph(String name){super(MainActivity.this);type=name;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
        void line(Canvas c,float... xy){Path path=new Path();path.moveTo(xy[0],xy[1]);for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);c.drawPath(path,p);}
        @Override public void onDraw(Canvas c){super.onDraw(c);float size=dp(24);c.save();c.translate((getWidth()-size)/2,(getHeight()-size)/2);c.scale(size/24,size/24);
            p.setColor(INK);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.8f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            switch(type){
                case "telegram":line(c,3,11,21,4,17,21,11,15,8,18,8,13,3,11);line(c,8,13,21,4);break;
                case "vk":p.setStyle(Paint.Style.FILL);p.setTextSize(12);p.setTypeface(Typeface.DEFAULT_BOLD);c.drawText("VK",2,16,p);break;
                case "x":line(c,4,3,20,21);line(c,20,3,4,21);break;
                case "github":c.drawCircle(12,12,9,p);line(c,7,10,7,6,10,8,14,8,17,6,17,10);c.drawOval(6,9,18,17,p);line(c,10,17,10,21);line(c,14,17,14,21);break;
                case "close":line(c,5,5,19,19);line(c,19,5,5,19);break;
                case "back":line(c,12,5,5,12,12,19);line(c,5,12,19,12);break;
                case "more":p.setStyle(Paint.Style.FILL);for(int i=0;i<3;i++)c.drawCircle(12,5+i*7,1.6f,p);break;
                case "open":line(c,3,7,3,19,21,19,21,8,12,8,10,5,3,5,3,7);break;
                case "share":line(c,8,11,16,6);line(c,8,13,16,18);c.drawCircle(6,12,2.5f,p);c.drawCircle(18,5,2.5f,p);c.drawCircle(18,19,2.5f,p);break;
                case "settings":c.drawCircle(12,12,3,p);c.drawCircle(12,12,8,p);for(int i=0;i<8;i++){double a=i*Math.PI/4;line(c,12+8*(float)Math.cos(a),12+8*(float)Math.sin(a),12+10.6f*(float)Math.cos(a),12+10.6f*(float)Math.sin(a));}break;
                case "report":c.drawRoundRect(3,4,21,17,3,3,p);line(c,8,17,8,21,12,17);line(c,12,8,12,11);p.setStyle(Paint.Style.FILL);c.drawCircle(12,13.8f,1,p);break;
                case "fit":line(c,3,5,3,19);line(c,21,5,21,19);if(strip!=null&&strip.isZoomedIn()){line(c,5,12,10,12,7,9);line(c,7,15,10,12);line(c,19,12,14,12,17,9);line(c,17,15,14,12);}else{line(c,10,12,5,12,8,9);line(c,8,15,5,12);line(c,14,12,19,12,16,9);line(c,16,15,19,12);}break;
            }c.restore();
        }
    }
    private void pick(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,2);}
    @Override protected void onActivityResult(int r,int c,Intent data){super.onActivityResult(r,c,data);if(r==2&&c==RESULT_OK&&data!=null&&data.getData()!=null){Uri u=data.getData();try{getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}open(u);}}
    private void open(Uri u){if(textMode!=null)textMode.finish();uri=u;String n=u.getLastPathSegment();try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())n=c.getString(0);}catch(Exception ignored){}title.setText(n==null?"Document":n);bar.setVisibility(View.VISIBLE);open.setVisibility(View.GONE);strip.open(u);updateFit();}
    private void updateFit(){fit.setVisibility(uri!=null&&prefs.getBoolean("fit",false)?View.VISIBLE:View.GONE);}
    private void share(){Intent s=new Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);s.setClipData(ClipData.newRawUri("PDF",uri));startActivity(Intent.createChooser(s,"Share PDF"));}
    // Keep the popup in the same window: the original DOWN/MOVE/UP stream
    // stays with the overflow button when the menu first appears mid-gesture.
    private boolean handleMenuGesture(View anchor,MotionEvent e){
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                menuPointerId=e.getPointerId(0);menuDownX=e.getRawX();menuDownY=e.getRawY();
                menuGestureMoved=false;anchor.setPressed(true);
                if(anchor.getBackground()!=null)anchor.getBackground().setHotspot(e.getX(),e.getY());
                menuHold=()->{if(menuPointerId!=-1)showMenu(anchor);};
                anchor.postDelayed(menuHold,180);
                return true;
            case MotionEvent.ACTION_MOVE:
                int i=e.findPointerIndex(menuPointerId);
                if(i<0)return true;
                float px=e.getX(i)+e.getRawX()-e.getX(),py=e.getY(i)+e.getRawY()-e.getY();
                int slop=ViewConfiguration.get(this).getScaledTouchSlop();
                if(Math.abs(px-menuDownX)>slop||Math.abs(py-menuDownY)>slop)menuGestureMoved=true;
                if(menuGestureMoved&&py-menuDownY>slop&&menuOverlay==null){
                    if(menuHold!=null)anchor.removeCallbacks(menuHold);
                    showMenu(anchor);
                }
                if(menuOverlay!=null&&menuGestureMoved)highlightMenuRow(px,py);
                return true;
            case MotionEvent.ACTION_UP:
                if(menuPointerId==-1)return true;
                int upSlop=ViewConfiguration.get(this).getScaledTouchSlop();
                if(Math.abs(e.getRawX()-menuDownX)>upSlop||Math.abs(e.getRawY()-menuDownY)>upSlop)menuGestureMoved=true;
                if(menuOverlay==null&&menuGestureMoved&&e.getRawY()-menuDownY>upSlop)showMenu(anchor);
                if(menuHold!=null)anchor.removeCallbacks(menuHold);
                menuHold=null;anchor.setPressed(false);menuPointerId=-1;
                if(menuOverlay==null){
                    if(!menuGestureMoved)anchor.performClick();
                }else if(menuGestureMoved){
                    highlightMenuRow(e.getRawX(),e.getRawY());
                    View selected=highlightedMenuRow;
                    if(selected!=null)selected.performClick();else dismissMenu();
                }else{clearMenuHighlight();}
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                if(menuHold!=null)anchor.removeCallbacks(menuHold);
                menuHold=null;menuPointerId=-1;anchor.setPressed(false);dismissMenu();
                return true;
        }
        return true;
    }
    private void showMenu(View anchor){
        if(menuOverlay!=null||isFinishing())return;
        FrameLayout host=findViewById(android.R.id.content);
        if(host==null||host.getWidth()==0)return;
        anchor.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        int[] h=new int[2],a=new int[2];host.getLocationOnScreen(h);anchor.getLocationOnScreen(a);
        menuOverlay=new FrameLayout(this);menuOverlay.setClipChildren(false);menuOverlay.setClipToPadding(false);
        menuOverlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        menuOverlay.setOnClickListener(v->dismissMenu());
        menuSurface=column();menuSurface.setPadding(0,dp(4),0,dp(4));
        menuSurface.setBackground(shape(PAPER,14));menuSurface.setClipToOutline(true);
        menuSurface.setElevation(dp(8));menuSurface.setClickable(true);
        menuRow(menuSurface,"open","Open PDF",()->{dismissMenu();pick();});
        if(uri!=null)menuRow(menuSurface,"share","Share",()->{dismissMenu();share();});
        menuRow(menuSurface,"settings","Settings & About",()->{dismissMenu();settings();});
        int width=Math.min(dp(232),host.getWidth()-dp(16)),height=2*dp(4)+dp(48)*menuSurface.getChildCount();
        int top=Math.max(dp(4),Math.min(a[1]-h[1]+anchor.getHeight()+dp(2),host.getHeight()-height-dp(8)));
        FrameLayout.LayoutParams mp=new FrameLayout.LayoutParams(width,height,Gravity.TOP|Gravity.RIGHT);
        mp.rightMargin=dp(8);mp.topMargin=top;
        menuWidth=width;menuLeft=h[0]+host.getWidth()-mp.rightMargin-width;menuTop=h[1]+top;
        menuOverlay.addView(menuSurface,mp);
        host.addView(menuOverlay,new FrameLayout.LayoutParams(-1,-1));
        menuSurface.setAlpha(0f);menuSurface.animate().alpha(1f).setDuration(100).start();
    }
    private void highlightMenuRow(float x,float y){
        if(menuSurface==null)return;
        View hit=null;
        float rowY=y-menuTop-dp(4);
        if(x>=menuLeft&&x<menuLeft+menuWidth&&rowY>=0){
            int index=(int)(rowY/dp(48));
            if(index<menuSurface.getChildCount())hit=menuSurface.getChildAt(index);
        }
        if(hit==highlightedMenuRow)return;
        clearMenuHighlight();highlightedMenuRow=hit;
        if(hit!=null){hit.setSelected(true);hit.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);}
    }
    private void clearMenuHighlight(){
        if(highlightedMenuRow!=null)highlightedMenuRow.setSelected(false);
        highlightedMenuRow=null;
    }
    private void dismissMenu(){
        clearMenuHighlight();
        if(menuOverlay!=null){
            if(menuSurface!=null)menuSurface.animate().cancel();
            ViewGroup parent=(ViewGroup)menuOverlay.getParent();
            if(parent!=null)parent.removeView(menuOverlay);
        }
        menuOverlay=null;menuSurface=null;
    }
    private void menuRow(LinearLayout l,String glyph,String label,Runnable task){
        LinearLayout item=new LinearLayout(this);item.setGravity(Gravity.CENTER_VERTICAL);item.setPadding(dp(12),0,dp(14),0);
        StateListDrawable content=new StateListDrawable();
        content.addState(new int[]{android.R.attr.state_selected},shape(PAPER==Color.WHITE?0xffe6e9ee:0xff45474a,0));
        content.addState(new int[]{android.R.attr.state_focused},shape(PAPER==Color.WHITE?0xffeef0f3:0xff45474a,0));
        content.addState(new int[]{},shape(Color.TRANSPARENT,0));
        item.setBackground(new RippleDrawable(ColorStateList.valueOf(0x19000000),content,shape(Color.WHITE,0)));
        Glyph g=new Glyph(glyph);g.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        item.addView(g,new LinearLayout.LayoutParams(dp(36),dp(48)));
        TextView t=text(label,15,INK);item.addView(t,new LinearLayout.LayoutParams(0,-2,1));
        item.setOnClickListener(v->task.run());item.setFocusable(true);
        l.addView(item,new LinearLayout.LayoutParams(-1,dp(48)));
    }
    private void settings(){
        if(textMode!=null)textMode.finish();
        if(settingsPanel!=null)return;
        reader.setVisibility(View.GONE);settingsPanel=column();settingsPanel.setBackgroundColor(PAPER);
        root.addView(settingsPanel,new LinearLayout.LayoutParams(-1,-1));
        LinearLayout top=toolbar();top.addView(icon("back","Back",()->closeSettings()),new LinearLayout.LayoutParams(dp(48),dp(48)));top.addView(toolbarTitle("Settings & About"),new LinearLayout.LayoutParams(0,-2,1));settingsPanel.addView(top,new LinearLayout.LayoutParams(-1,dp(56)));
        ScrollView sc=new ScrollView(this);LinearLayout l=column();l.setPadding(dp(20),dp(20),dp(20),dp(24));sc.addView(l);settingsPanel.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
        l.addView(text("Viewer",13,MUTED));
        menuRow(l,"settings","Theme: "+prefs.getString("theme","System"),()->{String[] modes={"System","Light","Dark"};new AlertDialog.Builder(this).setTitle("Theme").setItems(modes,(d,i)->{prefs.edit().putString("theme",modes[i]).apply();recreate();}).show();});Switch s=new Switch(this);s.setText("Fit Page (Beta)");s.setTextColor(INK);s.setTextSize(16);s.setChecked(prefs.getBoolean("fit",false));s.setSwitchPadding(dp(16));s.setThumbTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{ACCENT,0xffd5d8dd}));s.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{0xffa3b9d1,0xffb6bac1}));s.setOnCheckedChangeListener((b,c)->{prefs.edit().putBoolean("fit",c).apply();updateFit();});l.addView(s,new LinearLayout.LayoutParams(-1,dp(54)));
        View line=new View(this);line.setBackgroundColor(0xffe1e3e7);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.topMargin=dp(12);lp.bottomMargin=dp(20);l.addView(line,lp);
        l.addView(text("About",13,MUTED));TextView t=text("G PDF Viewer",19,INK);t.setPadding(0,dp(12),0,dp(4));l.addView(t);l.addView(text("0.6 · Lite\nSystem PdfRenderer · 0.05–64×",14,MUTED));
        TextView fullHint=text("Having trouble displaying PDFs? Try the free full version of G PDF Viewer with a built-in PDF engine (required for text selection on Android 11).",14,INK);fullHint.setPadding(0,dp(12),0,dp(12));l.addView(fullHint);
        menuRow(l,"report","Report an issue",()->{Intent i=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT,"G PDF Viewer 0.6 – issue").putExtra(Intent.EXTRA_TEXT,"G PDF Viewer 0.6\nAndroid "+Build.VERSION.RELEASE+"\nDevice: "+Build.MODEL+"\nIssue: ");startActivity(Intent.createChooser(i,"Share issue report"));});
        l.addView(text("Developer",13,MUTED));
        menuRow(l,"telegram","Telegram · @dimanytk",()->link("https://t.me/dimanytk"));
        menuRow(l,"vk","VK · dimanytk",()->link("https://vk.com/dimanytk"));
        menuRow(l,"x","X · @dimanytk",()->link("https://x.com/dimanytk"));
        menuRow(l,"github","GitHub · dimanytk",()->link("https://github.com/dimanytk"));
        l.addView(text("License",13,MUTED));l.addView(text("Free for personal, non-commercial use. Commercial use requires prior permission from the author.",14,INK));
        l.addView(text("Credits & Libraries",13,MUTED));
        menuRow(l,"open","Android PdfRenderer",()->link("https://developer.android.com/reference/android/graphics/pdf/PdfRenderer"));
        menuRow(l,"open","Android developer documentation",()->link("https://developer.android.com/"));
        TextView credit=text("Vibe-coded with ChatGPT ♡",11,MUTED);credit.setGravity(Gravity.CENTER);credit.setPadding(0,dp(24),0,dp(8));l.addView(credit);
    }
    private void copyText(String value){
        if(value==null||value.trim().isEmpty())return;
        android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("PDF text",value));Toast.makeText(this,"Copied",Toast.LENGTH_SHORT).show();
    }
    private void updateSelectionMenu(){
        if(textMode==null)return;
        if(strip.isSelecting())textMode.hide(600);
        else {textMode.hide(0);textMode.invalidateContentRect();}
    }
    private void selectedText(FullText.Selection selection){
        currentSelection=selection;
        if(selection==null||selection.text.trim().isEmpty()){if(textMode!=null){ActionMode mode=textMode;textMode=null;mode.finish();}return;}
        if(textMode!=null){updateSelectionMenu();return;}
        textMode=strip.startActionMode(new ActionMode.Callback2(){
            public boolean onCreateActionMode(ActionMode mode,Menu menu){
                menu.add(0,1,0,android.R.string.copy).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
                menu.add(0,2,1,android.R.string.selectAll).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
                menu.add(0,3,2,"Share").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);return true;
            }
            public boolean onPrepareActionMode(ActionMode mode,Menu menu){return false;}
            public void onGetContentRect(ActionMode mode,View view,Rect out){strip.selectionBounds(out);}
            public boolean onActionItemClicked(ActionMode mode,MenuItem item){
                if(currentSelection==null)return false;
                if(item.getItemId()==1){copyText(currentSelection.text);mode.finish();return true;}
                if(item.getItemId()==2){strip.selectAllText();return true;}
                if(item.getItemId()==3){String value=currentSelection.text;mode.finish();Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,value);startActivity(Intent.createChooser(share,"Share text"));return true;}
                return false;
            }
            public void onDestroyActionMode(ActionMode mode){textMode=null;currentSelection=null;strip.clearSelection();}
        },ActionMode.TYPE_FLOATING);
        updateSelectionMenu();
    }
    private void link(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){Toast.makeText(this,url,Toast.LENGTH_LONG).show();}}
    private void closeSettings(){if(settingsPanel!=null){root.removeView(settingsPanel);settingsPanel=null;reader.setVisibility(View.VISIBLE);}}
    @Override public void onBackPressed(){if(textMode!=null)textMode.finish();else if(menuOverlay!=null)dismissMenu();else if(settingsPanel!=null)closeSettings();else super.onBackPressed();}
    @Override public void onConfigurationChanged(android.content.res.Configuration c){dismissMenu();super.onConfigurationChanged(c);}
    @Override public void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);if(uri!=null)b.putString("uri",uri.toString());}
    @Override protected void onDestroy(){dismissMenu();if(textMode!=null)textMode.finish();strip.release();super.onDestroy();}
}
