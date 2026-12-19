package app.luma.pocket;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.provider.MediaStore;
import android.provider.MediaStore.MediaColumns;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** One pending MediaStore item. Never exposes reads, file paths or arbitrary destinations. */
public final class Gallery {
    private final ContentResolver resolver;
    private Uri item, last;
    private final Map<String,Uri> saved=new HashMap<>();
    private String token;
    synchronized Uri lastSaved(){return last;}
    synchronized Uri resolve(String key){return saved.get(key);}
    @JavascriptInterface public synchronized String savedKey(){return token;}
    @JavascriptInterface public synchronized void forgetKey(String key){saved.remove(key);}
    private OutputStream out;
    private long written, expected;
    private static final long LIMIT = 220L * 1024 * 1024;

    private final String suffix;
    private String pendingLabel="";
    @JavascriptInterface public synchronized void photoLabel(int style){
        String[] names={"_Original","_Natural","_Enhanced","_Document"};
        pendingLabel=style>=0&&style<names.length?names[style]:"";
    }
    Gallery(ContentResolver r) { this(r,""); }
    Gallery(ContentResolver r,String suffix) { resolver=r;this.suffix=suffix; }

    @JavascriptInterface public synchronized boolean begin(String mime, long total) {
        String label=pendingLabel;pendingLabel="";
        if (item != null || total < 1 || total > LIMIT) return false;
        try {
            String ext;
            switch(mime) {
                case "image/jpeg": ext=".jpg"; break;
                case "image/png": ext=".png"; break;
                case "image/webp": ext=".webp"; break;
                case "video/mp4": ext=".mp4"; break;
                case "video/webm": ext=".webm"; break;
                default: return false;
            }
            String name = "Luma_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.US).format(new Date()) + suffix + (mime.startsWith("image/")?label:"") + ext;
            ContentValues v = new ContentValues();
            v.put(MediaColumns.DISPLAY_NAME, name);
            v.put(MediaColumns.MIME_TYPE, mime);
            v.put(MediaColumns.RELATIVE_PATH,"DCIM/Luma");
            v.put(MediaColumns.IS_PENDING,1);
            item = resolver.insert(mime.startsWith("video/") ?
                     MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            if (item == null) return false;
            OutputStream stream = resolver.openOutputStream(item,"w");
            if (stream == null) throw new IOException();
            out = new BufferedOutputStream(stream);
            written=0; expected=total;
            return true;
        } catch (Exception e) { abort(); return false; }
    }
    @JavascriptInterface public synchronized boolean append(String chunk) {
        if (chunk==null || chunk.length()>300000 || out==null) return false;
        try {return write(Base64.decode(chunk,Base64.NO_WRAP));}
        catch(Exception e){abort(); return false;}
    }
    synchronized boolean write(byte[] bytes) {
        try {
            if(out==null || written+bytes.length>expected) throw new IOException();
            out.write(bytes); written+=bytes.length;
            return true;
        } catch(Exception e){abort();return false;}
    }
    @JavascriptInterface public synchronized boolean finish() {
        try {
            if(out==null || written!=expected) throw new IOException();
            out.close(); out=null;
            ContentValues v = new ContentValues();
            v.put(MediaColumns.IS_PENDING,0);
            if (resolver.update(item,v,null,null)!=1) throw new IOException();
            token=UUID.randomUUID().toString();
            last=item;
            saved.put(token,item);
            item=null;
            return true;
        } catch(Exception e){abort();return false;}
    }
    @JavascriptInterface public synchronized void abort() {
        try { if(out!=null)out.close(); } catch(Exception ignored){}
        try { if(item!=null)resolver.delete(item,null,null); } catch(Exception ignored){}
        out=null; item=null;
    }
}
