package org.gpdf.viewer.probe;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.graphics.*;
import io.legere.pdfiumandroid.PdfiumCore;
import io.legere.pdfiumandroid.PdfDocument;
import io.legere.pdfiumandroid.PdfPage;
import io.legere.pdfiumandroid.PdfTextPage;
import io.legere.pdfiumandroid.util.Config;
import java.util.function.Consumer;
import android.view.*;
import android.widget.OverScroller;
import android.util.LruCache;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public final class StripView extends View {
    private static final float MIN=.05f,MAX=64f,GAP=5f;
    private static final int TILE=512;
    private final Paint p=new Paint(3);
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicReference<List<Job>> latest=new AtomicReference<>(Collections.emptyList());
    private final AtomicBoolean pumping=new AtomicBoolean();
    private final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(48*1024*1024){
        @Override protected int sizeOf(String k,Bitmap b){return b.getAllocationByteCount();}
    };
    private PdfiumCore core;
    private PdfDocument renderer;
    private File cachedFile;
    private volatile boolean released;
    private volatile int textRequest;
    private FullText.Selection selected;
    private Consumer<FullText.Selection> selectionListener=s->{};
    private boolean selectDrag;
    private int handleDrag; private int fixedIndex; private float handleDX,handleDY;
    private Runnable selectionPositionChanged=()->{};
    private int anchorPage=-1, anchorStart, anchorEnd;
    private float lastTouchX,lastTouchY;
    private long lastRangeRequest;
    private volatile int generation;
    private int[] pw={},ph={};
    private double[] tops={};
    private double docHeight,docWidth,x,y;
    private float scale=1;
    private boolean ready,drag,scrollVisible,scaling;
    private final float density;
    private final OverScroller scroller;
    private final ScaleGestureDetector pinch;
    private final GestureDetector gesture;
    private Runnable toolbarToggle=()->{}, zoomChanged=()->{};
    private float dragOffset;
    private final Runnable hide=()->{scrollVisible=false;invalidate();};
    private String status="Open a PDF";
    private static class Job {
        final int g,page,left,top,w,h,sw,sh;
        final float level;final String key;
        Job(int g,int page,float level,int l,int t,int w,int h,int sw,int sh){
            this.g=g;this.page=page;this.level=level;this.left=l;this.top=t;this.w=w;this.h=h;this.sw=sw;this.sh=sh;
            key=g+":"+page+":"+Float.floatToIntBits(level)+":"+l+":"+t+":"+w+":"+h;
        }
    }
    public boolean dark=false;
    public StripView(Context c){
        super(c);density=getResources().getDisplayMetrics().density;setLayerType(View.LAYER_TYPE_HARDWARE,null);
        scroller=new OverScroller(c);
        pinch=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScaleBegin(ScaleGestureDetector d){scaling=true;scroller.forceFinished(true);return true;}
            @Override public boolean onScale(ScaleGestureDetector d){zoom(scale*d.getScaleFactor(),d.getFocusX(),d.getFocusY());return true;}
            @Override public void onScaleEnd(ScaleGestureDetector d){scaling=false;invalidate();}
        });pinch.setQuickScaleEnabled(false);
        gesture=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(android.view.MotionEvent e){scroller.forceFinished(true);return true;}
            @Override public boolean onScroll(MotionEvent a,MotionEvent b,float dx,float dy){if(!scaling&&!pinch.isInProgress()){x+=dx;y+=dy;clamp();showScroll();invalidate();}return true;}
            @Override public boolean onFling(MotionEvent a,MotionEvent b,float vx,float vy){
                if(!scaling){scroller.fling((int)x,(int)y,(int)-vx,(int)-vy,0,(int)Math.min(Integer.MAX_VALUE,maxX()),0,(int)Math.min(Integer.MAX_VALUE,maxY()));postInvalidateOnAnimation();}
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e){float fit=fitScale();zoom(scale>fit*1.35?fit:fit*2,e.getX(),e.getY());return true;}
            @Override public boolean onSingleTapConfirmed(MotionEvent e){if(selected!=null){clearSelection();return true;}toolbarToggle.run();return true;}
            @Override public void onLongPress(MotionEvent e){if(!scaling && !pinch.isInProgress()){selectDrag=true;anchorPage=-1;selectWord(e.getX(),e.getY());}}
        });
    }
    public void setToolbarToggle(Runnable r){toolbarToggle=r;}
    public void setZoomChanged(Runnable r){zoomChanged=r;}
    public boolean isReady(){return ready;}
    public boolean isZoomedIn(){return scale>fitScale();}
    private float fitScale(){return (float)Math.max(MIN,Math.min(MAX,(getWidth()-12*density)/Math.max(1,docWidth)));}
    public void fitWidth(){if(ready)zoom(fitScale(),getWidth()/2f,getHeight()/2f);}
    public void open(Uri uri){
        int g=++generation;++textRequest;selected=null;selectDrag=false;handleDrag=0;anchorPage=-1;ready=false;status="Loading PDF…";cache.evictAll();latest.set(Collections.emptyList());invalidate();
        worker.execute(()->{
            try{
                closeDocument();
                if(core==null)core=new PdfiumCore(getContext(),new Config());
                ParcelFileDescriptor fd=getContext().getContentResolver().openFileDescriptor(uri,"r");
                if(fd==null)throw new IOException("No file descriptor");
                if(fd.getStatSize()<0){
                    fd.close();
                    cachedFile=File.createTempFile("gpdf-",".pdf",getContext().getCacheDir());
                    try(InputStream in=getContext().getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(cachedFile)){
                        if(in==null)throw new IOException("Cannot read PDF");
                        byte[] buffer=new byte[65536];int read;
                        while((read=in.read(buffer))!=-1){if(g!=generation)return;out.write(buffer,0,read);}
                    }
                    fd=ParcelFileDescriptor.open(cachedFile,ParcelFileDescriptor.MODE_READ_ONLY);
                }
                try{renderer=core.newDocument(fd);}catch(Exception|LinkageError e){try{fd.close();}catch(Exception ignored){}throw e;}
                int n=renderer.getPageCount();if(n<1)throw new IOException("Empty PDF");
                int[] w=new int[n],h=new int[n];double[] t=new double[n];double total=0,mw=0;
                for(int i=0;i<n;i++){
                    if(g!=generation)return;
                    try(PdfPage page=renderer.openPage(i)){
                        w[i]=Math.max(1,page.getPageWidthPoint());h[i]=Math.max(1,page.getPageHeightPoint());t[i]=total;total+=h[i]+GAP;mw=Math.max(mw,w[i]);
                    }
                }
                final double width=mw,height=total-GAP;
                post(()->{
                    if(g!=generation)return;
                    pw=w;ph=h;tops=t;docWidth=width;docHeight=height;scale=fitScale();x=y=0;ready=true;status="";showScroll();zoomChanged.run();invalidate();
                });
            }catch(Exception|LinkageError e){closeDocument();post(()->{if(g==generation){status="Cannot open PDF\n"+e.getClass().getSimpleName();invalidate();}});}
        });
    }
    private double maxX(){return Math.max(0,docWidth*scale-getWidth());}
    private double maxY(){return Math.max(0,docHeight*scale-getHeight());}
    private double ox(){return docWidth*scale<=getWidth()?(getWidth()-docWidth*scale)/2:-x;}
    private double oy(){return docHeight*scale<=getHeight()?(getHeight()-docHeight*scale)/2:-y;}
    private void clamp(){x=Math.max(0,Math.min(x,maxX()));y=Math.max(0,Math.min(y,maxY()));}
    private void zoom(float n,float fx,float fy){
        if(!ready)return;
        double wx=(fx-ox())/scale,wy=(fy-oy())/scale;
        scale=Math.max(MIN,Math.min(MAX,n));x=wx*scale-fx;y=wy*scale-fy;clamp();showScroll();zoomChanged.run();invalidate();
    }
    private void showScroll(){selectionPositionChanged.run();scrollVisible=true;removeCallbacks(hide);if(!drag)postDelayed(hide,1300);}
    private float scrollMargin(){return Math.min(42*density,getHeight()/2f);}
    private float thumbY(){float m=scrollMargin();return m+(float)(maxY()==0?0:y/maxY())*Math.max(0,getHeight()-2*m);}
    private String pageLabel(){int i=first(Math.max(0,Math.min(docHeight,(getHeight()/2f-oy())/scale)));return (i+1)+" / "+pw.length;}
    private float labelWidth(){p.setTextSize(14*density);return p.measureText(pageLabel())+22*density;}
    private boolean thumbHit(float tx,float ty){
        if(!scrollVisible&&!drag)return false;
        float half=(drag?36:30)*density, exposed=(drag?43:35)*density;
        float dy=Math.abs(ty-thumbY());
        if(dy>half)return false;
        float left=getWidth()-exposed;
        // Only the visible curved handle is interactive, not the label or hidden edge.
        float curve=half-(float)Math.sqrt(Math.max(0,half*half-dy*dy));
        return tx>=left+curve&&tx<=getWidth();
    }
    private void dragTo(float pos){float margin=scrollMargin();float t=Math.max(1,getHeight()-2*margin);y=Math.max(0,Math.min(1,(pos-dragOffset-margin)/t))*maxY();clamp();invalidate();}
    @Override public void computeScroll(){if(scroller.computeScrollOffset()){x=scroller.getCurrX();y=scroller.getCurrY();clamp();showScroll();postInvalidateOnAnimation();}}
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){super.onSizeChanged(w,h,ow,oh);if(ready){if(ow==0)scale=fitScale();clamp();}}
    @Override public boolean onTouchEvent(MotionEvent e){
        if(!ready)return true;
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN && selected!=null){
            int hit=hitHandle(e.getX(),e.getY());
            if(hit!=0){
                handleDrag=hit; scroller.forceFinished(true);
                PointF p=handlePoint(hit);
                handleDX=p.x-e.getX();handleDY=p.y-e.getY()-10*density;
                anchorPage=selected.hit.page;
                fixedIndex=hit==1?selected.hit.start+selected.hit.count-1:selected.hit.start;
                performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE);
                selectionPositionChanged.run();return true;
            }
        }
        if(handleDrag!=0){
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP){
                float xx=e.getX()+handleDX,yy=e.getY()+handleDY;
                long now=android.os.SystemClock.uptimeMillis();
                if(action==MotionEvent.ACTION_UP||now-lastRangeRequest>35){lastRangeRequest=now;moveHandle(xx,yy);}
            }
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||e.getPointerCount()>1){
                handleDrag=0;anchorPage=-1;selectionPositionChanged.run();invalidate();
            }
            return true;
        }
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN&&maxY()>0&&thumbHit(e.getX(),e.getY())){
            dragOffset=e.getY()-thumbY();
            drag=true;scroller.forceFinished(true);showScroll();
        }
        if(drag){
            if(e.getActionMasked()!=MotionEvent.ACTION_CANCEL)dragTo(e.getY());
            if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){drag=false;showScroll();}
            return true;
        }
        lastTouchX=e.getX();lastTouchY=e.getY();
        if(selectDrag){
            if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&anchorPage>=0){
                long now=android.os.SystemClock.uptimeMillis();
                if(now-lastRangeRequest>70){lastRangeRequest=now;extendSelection(e.getX(),e.getY());}
            }
            if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL||e.getPointerCount()>1){
                if(e.getActionMasked()==MotionEvent.ACTION_UP&&anchorPage>=0)extendSelection(e.getX(),e.getY());
                selectDrag=false;anchorPage=-1;MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);gesture.onTouchEvent(cancel);pinch.onTouchEvent(cancel);cancel.recycle();showScroll();selectionPositionChanged.run();
            }
            return true;
        }
        pinch.onTouchEvent(e);if(!pinch.isInProgress())gesture.onTouchEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_CANCEL||e.getActionMasked()==MotionEvent.ACTION_UP){scaling=false;showScroll();}
        return true;
    }
    private int first(double pos){
        int a=0,b=pw.length-1;while(a<b){int m=(a+b)/2;if(tops[m]+ph[m]<pos)a=m+1;else b=m;}return a;
    }
    private float level(){return (float)Math.max(MIN,Math.min(MAX,Math.pow(2,Math.round(Math.log(scale)/Math.log(2)*2)/2.0)));}
    @Override protected void onDraw(Canvas c){
        c.drawColor(dark?0xff303134:0xffe9eaec);
        if(!ready){
            p.setColor(0xff4a505b);p.setTextSize(16*density);p.setTextAlign(Paint.Align.CENTER);
            int i=0;for(String line:status.split("\n"))c.drawText(line,getWidth()/2f,getHeight()/2f+i++*24*density,p);return;
        }
        double sx=ox(),sy=oy();float l=level();
        int a=first(Math.max(0,-sy/scale));int last=a;
        List<Job> previews=new ArrayList<>(),tiles=new ArrayList<>();int g=generation;
        for(int i=a;i<pw.length;i++){
            float top=(float)(sy+tops[i]*scale);if(top>getHeight())break;
            float left=(float)(sx+(docWidth-pw[i])*scale/2);RectF r=new RectF(left,top,left+pw[i]*scale,top+ph[i]*scale);
            if(r.bottom<0)continue;last=i;p.setColor(Color.WHITE);c.drawRect(r,p);
            if(!RectF.intersects(r,new RectF(0,0,getWidth(),getHeight())))continue;
            float pl=Math.min(.35f,Math.min(440f/pw[i],440f/ph[i]));
            int pW=Math.max(1,(int)Math.ceil(pw[i]*pl)),pH=Math.max(1,(int)Math.ceil(ph[i]*pl));
            Job preview=new Job(g,i,pl,0,0,pW,pH,pW,pH);
            Bitmap pb=cache.get(preview.key);
            if(pb!=null)c.drawBitmap(pb,null,r,p);else if(l>pl&&previews.size()<48)previews.add(preview);
            int sw=Math.max(1,(int)Math.ceil(pw[i]*l)),sh=Math.max(1,(int)Math.ceil(ph[i]*l));
            int x0=Math.max(0,(int)Math.floor((-left/scale*l)/TILE)*TILE),y0=Math.max(0,(int)Math.floor((-top/scale*l)/TILE)*TILE);
            int x1=Math.min(sw,(int)Math.ceil((getWidth()-left)/scale*l)),y1=Math.min(sh,(int)Math.ceil((getHeight()-top)/scale*l));
            for(int j=y0;j<y1;j+=TILE)for(int k=x0;k<x1;k+=TILE){
                int w=Math.min(TILE,sw-k),h=Math.min(TILE,sh-j);if(w<1||h<1)continue;
                Job job=new Job(g,i,l,k,j,w,h,sw,sh);Bitmap b=cache.get(job.key);
                if(b!=null){float f=scale/l;c.drawBitmap(b,null,new RectF(left+k*f,top+j*f,left+(k+w)*f,top+(j+h)*f),p);}
                else if(tiles.size()<110)tiles.add(job);
            }
            if(selected!=null && selected.hit.page==i){
                p.setColor(0x665599FF);
                for(RectF box:selected.boxes)c.drawRect(left+box.left*scale,top+box.top*scale,left+box.right*scale,top+box.bottom*scale,p);
            }
        }
        drawSelectionHandles(c);
        List<Job> next=new ArrayList<>();next.addAll(previews);next.addAll(tiles);latest.set(next);pump();
        if((scrollVisible||drag)&&maxY()>0){
            float py=thumbY(), half=(drag?36:30)*density, exposed=(drag?43:35)*density;
            float left=getWidth()-exposed, radius=half;
            p.setColor(Color.WHITE);p.setStyle(Paint.Style.FILL);p.setShadowLayer(3*density,0,1.5f*density,0x35000000);
            c.drawRoundRect(left,py-half,getWidth()+radius,py+half,radius,radius,p);
            p.setTextSize(14*density);p.setTextAlign(Paint.Align.CENTER);
            String label=pageLabel();float lw=labelWidth(), gap=6*density;
            float lr=left-gap,ll=lr-lw;
            c.drawRoundRect(ll,py-17*density,lr,py+17*density,10*density,10*density,p);
            p.clearShadowLayer();p.setColor(Color.BLACK);
            Paint.FontMetrics fm=p.getFontMetrics();c.drawText(label,(ll+lr)/2,py-(fm.ascent+fm.descent)/2,p);
            float cx=left+exposed*.57f, k=5*density;
            p.setStrokeWidth(1.9f*density);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setStyle(Paint.Style.STROKE);
            Path arrows=new Path();arrows.moveTo(cx-k,py-8*density);arrows.lineTo(cx,py-13*density);arrows.lineTo(cx+k,py-8*density);
            arrows.moveTo(cx-k,py+8*density);arrows.lineTo(cx,py+13*density);arrows.lineTo(cx+k,py+8*density);c.drawPath(arrows,p);p.setStyle(Paint.Style.FILL);
        }
    }
    public void setSelectionPositionChanged(Runnable r){selectionPositionChanged=r;}
    public boolean isSelecting(){return selectDrag||handleDrag!=0;}
    private RectF screenBox(RectF b,int i){
        float l=(float)(ox()+(docWidth-pw[i])*scale/2),t=(float)(oy()+tops[i]*scale);
        return new RectF(l+b.left*scale,t+b.top*scale,l+b.right*scale,t+b.bottom*scale);
    }
    public void selectionBounds(Rect out){
        out.setEmpty();
        if(selected==null)return;
        for(RectF b:selected.boxes){RectF q=screenBox(b,selected.hit.page);if(q.intersect(0,0,getWidth(),getHeight())){Rect r=new Rect();q.roundOut(r);out.union(r);}}
    }
    private PointF handlePoint(int end){
        if(selected==null||selected.boxes.isEmpty())return null;
        RectF b=screenBox(selected.boxes.get(end==1?0:selected.boxes.size()-1),selected.hit.page);
        return new PointF(end==1?b.left:b.right,b.bottom);
    }
    private int hitHandle(float x,float y){
        float best=28*density;int hit=0;
        for(int i=1;i<=2;i++){PointF q=handlePoint(i);if(q==null)continue;float d=(float)Math.hypot(x-(q.x+(i==1?-7:7)*density),y-(q.y+9*density));if(d<best){best=d;hit=i;}}
        return hit;
    }
    private void drawSelectionHandles(Canvas c){
        if(selected==null)return;
        p.setColor(0xff1a73e8);p.setStyle(Paint.Style.FILL);
        for(int i=1;i<=2;i++){
            PointF q=handlePoint(i);if(q==null||q.y<0||q.y>getHeight())continue;
            float r=9*density, cx=q.x+(i==1?-r:r),cy=q.y+r;
            Path path=new Path();path.moveTo(q.x,q.y);path.lineTo(cx,q.y);path.arcTo(cx-r,cy-r,cx+r,cy+r,-90,i==1?-270:270,false);path.close();c.drawPath(path,p);
        }
    }
    private void moveHandle(float px,float py){
        int i=anchorPage;if(i<0||selected==null)return;
        int g=generation,request=++textRequest,w=pw[i],h=ph[i],fixed=fixedIndex,which=handleDrag;
        float xx=Math.max(0,Math.min(w,pageX(i,px))),yy=Math.max(0,Math.min(h,pageY(i,py)));
        worker.execute(()->{
            if(g!=generation||request!=textRequest||renderer==null)return;
            try(PdfPage page=renderer.openPage(i);PdfTextPage text=page.openTextPage()){
                int index=FullText.charAt(page,text,xx,yy,w,h);if(index<0)return;
                int a=which==1?Math.min(index,fixed):fixed,b=which==1?fixed:Math.max(index,fixed);
                FullText.Selection value=FullText.range(page,text,new FullText.Hit(i,a,b-a+1),w,h);
                post(()->{if(g==generation&&request==textRequest&&!released&&value!=null&&!value.boxes.isEmpty()){
                    boolean changed=selected==null||selected.hit.start!=value.hit.start||selected.hit.count!=value.hit.count;
                    selected=value;if(changed&&handleDrag!=0)performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE);
                    invalidate();selectionListener.accept(value);
                }});
            }catch(Exception e){android.util.Log.w("GPdfFull","Handle move failed",e);}
        });
    }
    public void selectAllText(){
        if(!ready)return;
        int i=selected==null?currentPage():selected.hit.page,g=generation,request=++textRequest,w=pw[i],h=ph[i];
        worker.execute(()->{
            if(g!=generation||request!=textRequest||renderer==null)return;
            try(PdfPage page=renderer.openPage(i);PdfTextPage text=page.openTextPage()){
                FullText.Selection value=FullText.range(page,text,new FullText.Hit(i,0,text.textPageCountChars()),w,h);
                post(()->{if(g==generation&&request==textRequest&&!released&&value!=null){selected=value;invalidate();selectionListener.accept(value);}});
            }catch(Exception e){android.util.Log.w("GPdfFull","Select all failed",e);}
        });
    }
    private void pump(){
        if(released||latest.get().isEmpty()||!pumping.compareAndSet(false,true))return;
        worker.execute(()->{
            try{
                while(!released){
                    List<Job> jobs=latest.getAndSet(Collections.emptyList());if(jobs.isEmpty())break;
                    int budget=0;
                    for(int ji=0;ji<jobs.size();ji++){
                        Job j=jobs.get(ji);
                        if(j.g!=generation)break;if(!latest.get().isEmpty())break;
                        if(cache.get(j.key)!=null||renderer==null)continue;
                        if(budget++>=6){latest.compareAndSet(Collections.emptyList(),new ArrayList<>(jobs.subList(ji,jobs.size())));break;}
                        try(PdfPage page=renderer.openPage(j.page)){
                            Bitmap b=Bitmap.createBitmap(j.w,j.h,Bitmap.Config.ARGB_8888);b.eraseColor(Color.WHITE);
                            page.renderPageBitmap(b,-j.left,-j.top,j.sw,j.sh,true,false,Color.WHITE,Color.WHITE);
                            if(j.g==generation){cache.put(j.key,b);postInvalidateOnAnimation();}
                        }catch(Exception|LinkageError e){android.util.Log.w("GPdfFull","Render tile failed",e);}
                    }
                    break; // yield the worker to queued selection and document tasks
                }
            }finally{pumping.set(false);post(()->{if(!released&&!latest.get().isEmpty())pump();});}
        });
    }
    private void closeDocument(){
        try{if(renderer!=null)renderer.close();}catch(Exception e){android.util.Log.w("GPdfFull","Close failed",e);}finally{renderer=null;if(cachedFile!=null){cachedFile.delete();cachedFile=null;}}
    }
    public void setSelectionListener(Consumer<FullText.Selection> listener){selectionListener=listener;}
    public void clearSelection(){++textRequest;selected=null;selectDrag=false;handleDrag=0;anchorPage=-1;invalidate();selectionListener.accept(null);}
    public int currentPage(){return ready?first(Math.max(0,Math.min(docHeight,(getHeight()/2f-oy())/scale))):0;}
    private int pageAt(float px,float py){
        if(!ready)return -1;
        int i=first(Math.max(0,(py-oy())/scale));
        double left=ox()+(docWidth-pw[i])*scale/2, top=oy()+tops[i]*scale;
        return px>=left&&px<=left+pw[i]*scale&&py>=top&&py<=top+ph[i]*scale?i:-1;
    }
    private float pageX(int i,float px){return (float)((px-ox()-(docWidth-pw[i])*scale/2)/scale);}
    private float pageY(int i,float py){return (float)((py-oy()-tops[i]*scale)/scale);}
    private void selectWord(float px,float py){
        int i=pageAt(px,py);if(i<0){selectDrag=false;return;}
        int g=generation, request=++textRequest,w=pw[i],h=ph[i];float xx=pageX(i,px),yy=pageY(i,py);
        worker.execute(()->{
            FullText.Selection result=null;
            try{if(g==generation&&renderer!=null)try(PdfPage page=renderer.openPage(i);PdfTextPage text=page.openTextPage()){result=FullText.word(page,text,i,xx,yy,w,h);}}
            catch(Exception e){android.util.Log.w("GPdfFull","Selection failed",e);}
            FullText.Selection value=result;
            post(()->{if(g!=generation||request!=textRequest||released)return;selected=value;
                if(value!=null&&!value.text.trim().isEmpty())performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                if(value!=null&&selectDrag){anchorPage=i;anchorStart=value.hit.start;anchorEnd=anchorStart+value.hit.count;extendSelection(lastTouchX,lastTouchY);}
                if(value==null)selectDrag=false;
                invalidate();selectionListener.accept(value);});
        });
    }
    private void extendSelection(float px,float py){
        int i=anchorPage;if(i<0||pageAt(px,py)!=i)return;
        int g=generation,request=++textRequest,w=pw[i],h=ph[i],start=anchorStart,end=anchorEnd;
        float xx=pageX(i,px),yy=pageY(i,py);
        worker.execute(()->{
            if(g!=generation||request!=textRequest||renderer==null)return;
            try(PdfPage page=renderer.openPage(i);PdfTextPage text=page.openTextPage()){
                int index=FullText.charAt(page,text,xx,yy,w,h);if(index<0)return;
                int a=Math.min(start,index),b=Math.max(end,index+1);
                FullText.Selection value=FullText.range(page,text,new FullText.Hit(i,a,b-a),w,h);
                post(()->{if(g==generation&&request==textRequest&&!released){selected=value;invalidate();selectionListener.accept(value);}});
            }catch(Exception e){android.util.Log.w("GPdfFull","Selection failed",e);}
        });
    }
    public void readPage(int i,Consumer<String> done){
        if(!ready){done.accept("");return;}
        int g=generation;worker.execute(()->{
            String value="";
            try{if(g==generation&&renderer!=null)try(PdfPage page=renderer.openPage(i);PdfTextPage text=page.openTextPage()){value=FullText.read(text);}}
            catch(Exception e){android.util.Log.w("GPdfFull","Text extraction failed",e);}
            String s=value;post(()->{if(g==generation&&!released)done.accept(s);});
        });
    }
    public void cancelSearch(){++textRequest;}
    public void findText(String query,Consumer<List<FullText.Hit>> done){
        int g=generation,request=++textRequest;
        int count=pw.length;
        worker.execute(()->{
            ArrayList<FullText.Hit> hits=new ArrayList<>();
            for(int i=0;i<count && hits.size()<1000;i++){
                if(g!=generation||request!=textRequest||renderer==null)return;
                try(PdfPage page=renderer.openPage(i);PdfTextPage text=page.openTextPage()){
                    String s=FullText.read(text);
                    for(int j=0;j<=s.length()-query.length()&&hits.size()<1000;){
                        if(s.regionMatches(true,j,query,0,query.length())){hits.add(new FullText.Hit(i,j,query.length()));j+=query.length();}else j++;
                    }
                }catch(Exception e){android.util.Log.w("GPdfFull","Search page failed",e);}
            }
            post(()->{if(g==generation&&request==textRequest&&!released)done.accept(hits);});
        });
    }
    public void showHit(FullText.Hit hit){
        if(!ready||hit.page<0||hit.page>=pw.length)return;
        int i=hit.page,g=generation,request=++textRequest,w=pw[i],h=ph[i];
        worker.execute(()->{
            if(g!=generation||renderer==null)return;
            try(PdfPage page=renderer.openPage(i);PdfTextPage text=page.openTextPage()){
                FullText.Selection value=FullText.range(page,text,hit,w,h);
                post(()->{if(g!=generation||request!=textRequest||released)return;
                    selected=value;scroller.forceFinished(true);
                    if(scale<fitScale()){scale=fitScale();zoomChanged.run();}
                    double offset=value.boxes.isEmpty()?0:value.boxes.get(0).centerY();
                    y=(tops[i]+offset)*scale-getHeight()/2f;
                    if(!value.boxes.isEmpty())x=((docWidth-pw[i])/2+value.boxes.get(0).centerX())*scale-getWidth()/2f;
                    clamp();showScroll();invalidate();selectionListener.accept(value);
                });
            }catch(Exception e){android.util.Log.w("GPdfFull","Search result failed",e);}
        });
    }
    public void release(){released=true;++generation;++textRequest;latest.set(Collections.emptyList());removeCallbacks(hide);worker.execute(this::closeDocument);worker.shutdown();}
}
