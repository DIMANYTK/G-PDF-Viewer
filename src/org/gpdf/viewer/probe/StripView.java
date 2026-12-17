package org.gpdf.viewer.probe;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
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
    private PdfRenderer renderer;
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
            @Override public boolean onSingleTapConfirmed(MotionEvent e){toolbarToggle.run();return true;}
        });
    }
    public void setToolbarToggle(Runnable r){toolbarToggle=r;}
    public void setZoomChanged(Runnable r){zoomChanged=r;}
    public boolean isReady(){return ready;}
    public boolean isZoomedIn(){return scale>fitScale();}
    private float fitScale(){return (float)Math.max(MIN,Math.min(MAX,(getWidth()-12*density)/Math.max(1,docWidth)));}
    public void fitWidth(){if(ready)zoom(fitScale(),getWidth()/2f,getHeight()/2f);}
    public void open(Uri uri){
        int g=++generation;ready=false;status="Loading PDF…";cache.evictAll();latest.set(Collections.emptyList());invalidate();
        worker.execute(()->{
            try{
                if(renderer!=null){renderer.close();renderer=null;}
                ParcelFileDescriptor fd=getContext().getContentResolver().openFileDescriptor(uri,"r");
                if(fd==null)throw new IOException("No file descriptor");
                try{renderer=new PdfRenderer(fd);}catch(Exception e){try{fd.close();}catch(Exception ignored){}throw e;}
                int n=renderer.getPageCount();if(n<1)throw new IOException("Empty PDF");
                int[] w=new int[n],h=new int[n];double[] t=new double[n];double total=0,mw=0;
                for(int i=0;i<n;i++){
                    if(g!=generation)return;
                    try(PdfRenderer.Page page=renderer.openPage(i)){
                        w[i]=page.getWidth();h[i]=page.getHeight();t[i]=total;total+=h[i]+GAP;mw=Math.max(mw,w[i]);
                    }
                }
                final double width=mw,height=total-GAP;
                post(()->{
                    if(g!=generation)return;
                    pw=w;ph=h;tops=t;docWidth=width;docHeight=height;scale=fitScale();x=y=0;ready=true;status="";showScroll();zoomChanged.run();invalidate();
                });
            }catch(Exception e){post(()->{if(g==generation){status="Cannot open PDF\n"+e.getClass().getSimpleName();invalidate();}});}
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
    private void showScroll(){scrollVisible=true;removeCallbacks(hide);if(!drag)postDelayed(hide,1300);}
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
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN&&maxY()>0&&thumbHit(e.getX(),e.getY())){
            dragOffset=e.getY()-thumbY();
            drag=true;scroller.forceFinished(true);showScroll();
        }
        if(drag){
            if(e.getActionMasked()!=MotionEvent.ACTION_CANCEL)dragTo(e.getY());
            if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){drag=false;showScroll();}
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
        }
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
    private void pump(){
        if(latest.get().isEmpty()||!pumping.compareAndSet(false,true))return;
        worker.execute(()->{
            try{
                while(true){
                    List<Job> jobs=latest.getAndSet(Collections.emptyList());if(jobs.isEmpty())break;
                    for(Job j:jobs){
                        if(j.g!=generation)break;if(!latest.get().isEmpty())break;
                        if(cache.get(j.key)!=null||renderer==null)continue;
                        try(PdfRenderer.Page page=renderer.openPage(j.page)){
                            Bitmap b=Bitmap.createBitmap(j.w,j.h,Bitmap.Config.ARGB_8888);b.eraseColor(Color.WHITE);
                            Matrix m=new Matrix();m.setScale(j.level,j.level);m.postTranslate(-j.left,-j.top);
                            page.render(b,null,m,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                            if(j.g==generation){cache.put(j.key,b);postInvalidateOnAnimation();}
                        }catch(Exception e){android.util.Log.w("GPdfProbe","Render tile failed",e);}
                    }
                }
            }finally{pumping.set(false);post(()->pump());}
        });
    }
    public void release(){++generation;latest.set(Collections.emptyList());removeCallbacks(hide);worker.execute(()->{if(renderer!=null)renderer.close();renderer=null;});worker.shutdown();}
}
