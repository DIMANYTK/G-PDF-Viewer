package org.gpdf.viewer.probe;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.graphics.pdf.content.PdfPageTextContent;
import android.graphics.pdf.models.selection.PageSelection;
import android.graphics.pdf.models.selection.SelectionBoundary;
import java.util.*;

final class FullText {
    static final class Hit {
        final int page,start,count;
        Hit(int p,int s,int c){page=p;start=s;count=c;}
    }
    static final class Selection {
        final Hit hit;final String text;final List<RectF> boxes;
        Selection(Hit h,String t,List<RectF> b){hit=h;text=t;boxes=b;}
    }
    // Called only on API 35+; no bundled PDF engine in Lite.
    private static Selection from(PageSelection s,int i){
        if(s==null)return null;
        int a=s.getStart().getIndex(),b=s.getStop().getIndex();
        if(a<0||b<0)return null;
        ArrayList<RectF> boxes=new ArrayList<>();StringBuilder text=new StringBuilder();
        for(PdfPageTextContent c:s.getSelectedTextContents()){
            if(text.length()>0)text.append("\n");text.append(c.getText());
            for(RectF r:c.getBounds()){RectF q=new RectF(r);q.sort();if(!q.isEmpty())boxes.add(q);}
        }
        if(boxes.isEmpty()||text.toString().trim().isEmpty())return null;
        return new Selection(new Hit(i,Math.min(a,b),Math.abs(a-b)+1),text.toString(),boxes);
    }
    static Selection word(PdfRenderer.Page p,int i,float x,float y){
        SelectionBoundary b=new SelectionBoundary(new Point(Math.round(x),Math.round(y)));
        return from(p.selectContent(b,b),i);
    }
    static Selection move(PdfRenderer.Page p,int i,int fixed,int which,float x,float y){
        SelectionBoundary f=new SelectionBoundary(Math.max(0,fixed)),b=new SelectionBoundary(new Point(Math.round(x),Math.round(y)));
        return from(which==1?p.selectContent(b,f):p.selectContent(f,b),i);
    }
    static Selection extend(PdfRenderer.Page p,int i,int start,int end,float x,float y){
        Selection w=word(p,i,x,y);if(w==null)return null;
        int a=Math.min(start,w.hit.start),b=Math.max(end-1,w.hit.start+w.hit.count-1);
        return from(p.selectContent(new SelectionBoundary(a),new SelectionBoundary(b)),i);
    }
    static Selection all(PdfRenderer.Page p,int i){
        return from(p.selectContent(new SelectionBoundary(0),new SelectionBoundary(Integer.MAX_VALUE)),i);
    }
}
