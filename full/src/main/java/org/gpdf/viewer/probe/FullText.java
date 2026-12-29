package org.gpdf.viewer.probe;

import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.PointF;
import io.legere.pdfiumandroid.PdfPage;
import io.legere.pdfiumandroid.PdfTextPage;

import java.util.ArrayList;
import java.util.List;

/** Text coordinates are mapped through PDFium, including rotated/cropped pages. */
final class FullText {
    static final class Hit {
        final int page, start, count;
        Hit(int page, int start, int count) { this.page=page; this.start=start; this.count=count; }
    }
    static final class Selection {
        final Hit hit;
        final String text;
        final List<RectF> boxes;
        Selection(Hit hit,String text,List<RectF> boxes) { this.hit=hit; this.text=text; this.boxes=boxes; }
    }
    static String read(PdfTextPage text) {
        int n=text.textPageCountChars();
        if(n<=0) return "";
        String s=text.textPageGetTextLegacy(0,n);
        return s==null?"":s;
    }
    static Selection range(PdfPage page, PdfTextPage text, Hit hit, int width, int height) {
        int n=text.textPageCountChars();
        int start=Math.max(0,Math.min(hit.start,n)), count=Math.max(0,Math.min(hit.count,n-start));
        String value=count==0?"":text.textPageGetTextLegacy(start,count);
        ArrayList<RectF> boxes=new ArrayList<>();
        if(count>0) {
            int rectCount=text.textPageCountRects(start,count);
            for(int i=0;i<rectCount;i++) {
                RectF b=text.textPageGetRect(i);
                if(b==null) continue;
                Rect r=page.mapRectToDevice(0,0,width*4,height*4,0,b);
                RectF rect=new RectF(r.left/4f,r.top/4f,r.right/4f,r.bottom/4f);rect.sort();if(!rect.isEmpty()) boxes.add(rect);
            }
        }
        return new Selection(new Hit(hit.page,start,count),value==null?"":value,boxes);
    }
    static int charAt(PdfPage page,PdfTextPage text,float x,float y,int width,int height) {
        PointF p=page.mapDeviceCoordsToPage(0,0,width,height,0,Math.round(x),Math.round(y));
        int i=text.textPageGetCharIndexAtPos(p.x,p.y,4.0,4.0);
        return i>=0?i:text.textPageGetCharIndexAtPos(p.x,p.y,12.0,12.0);
    }
    static boolean wordChar(char c) { return !Character.isWhitespace(c) && !Character.isISOControl(c); }
    static Selection word(PdfPage page,PdfTextPage text,int pageIndex,float x,float y,int width,int height) {
        int index=charAt(page,text,x,y,width,height), n=text.textPageCountChars();
        if(index<0||index>=n) return null;
        int a=index,b=index+1;
        if(wordChar(text.textPageGetUnicode(index))) {
            while(a>0 && wordChar(text.textPageGetUnicode(a-1))) a--;
            while(b<n && wordChar(text.textPageGetUnicode(b))) b++;
        }
        return range(page,text,new Hit(pageIndex,a,b-a),width,height);
    }
}
