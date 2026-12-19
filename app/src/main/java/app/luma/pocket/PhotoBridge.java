package app.luma.pocket;

import android.graphics.BitmapFactory;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One bounded JPEG job at a time. Only the normal local camera page receives this bridge. */
public final class PhotoBridge {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final File cache;
    private byte[] input,output;
    private int position,epoch;
    private boolean running;
    PhotoBridge(File cache){this.cache=cache;}

    @JavascriptInterface public synchronized boolean begin(String mime,int length){
        if(worker.isShutdown()||running||input!=null||!"image/jpeg".equals(mime)
                ||length<32||length>24000000)return false;
        abort();
        try{input=new byte[length];return true;}
        catch(OutOfMemoryError e){return false;}
    }
    @JavascriptInterface public synchronized boolean append(String packet){
        if(input==null||packet==null||packet.length()>262144)return false;
        try{
            byte[] bytes=Base64.decode(packet,Base64.NO_WRAP);
            if(bytes.length>input.length-position)return false;
            System.arraycopy(bytes,0,input,position,bytes.length);
            position+=bytes.length;return true;
        }catch(IllegalArgumentException ex){return false;}
    }
    @JavascriptInterface public synchronized boolean process(int style){
        if(input==null||position!=input.length||style<1||style>3||running||worker.isShutdown())return false;
        final int id=epoch;
        byte[] source=input;input=null;position=0;running=true;
        worker.execute(()->{
            byte[] result=null;
            try{
                BitmapFactory.Options bounds=new BitmapFactory.Options();
                bounds.inJustDecodeBounds=true;
                BitmapFactory.decodeByteArray(source,0,source.length,bounds);
                if("image/jpeg".equals(bounds.outMimeType)&&bounds.outWidth>2&&bounds.outHeight>2)
                    result=FullPhoto.render(cache,source,style,bounds.outWidth,bounds.outHeight);
            }catch(Exception|OutOfMemoryError ignored){ /* The page retains the original. */ }
            synchronized(PhotoBridge.this){
                if(epoch==id)output=result;
                running=false;
            }
        });
        return true;
    }
    @JavascriptInterface public synchronized int size(){
        return running?0:output==null?-1:output.length;
    }
    @JavascriptInterface public synchronized String read(){
        if(output==null||position>=output.length)return "";
        int n=Math.min(192*1024,output.length-position);
        String packet=Base64.encodeToString(output,position,n,Base64.NO_WRAP);
        position+=n;return packet;
    }
    @JavascriptInterface public synchronized void abort(){epoch++;input=null;output=null;position=0;}
    synchronized void close(){abort();worker.shutdownNow();}
}
