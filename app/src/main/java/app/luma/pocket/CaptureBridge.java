package app.luma.pocket;

import android.util.Base64;
import android.webkit.JavascriptInterface;
import java.io.ByteArrayOutputStream;
import java.util.function.Consumer;

/** Bounded transfer from Luma's local viewfinder to the Android review dialog. */
public final class CaptureBridge {
    private final Consumer<byte[]> callback;
    private ByteArrayOutputStream pending;
    private int expected;
    CaptureBridge(Consumer<byte[]> callback){this.callback=callback;}
    @JavascriptInterface public synchronized boolean begin(String type,long size){
        pending=null;
        if(!"image/jpeg".equals(type)||size<4||size>32L*1024*1024)return false;
        expected=(int)size;
        pending=new ByteArrayOutputStream(expected);
        return true;
    }
    @JavascriptInterface public synchronized boolean append(String packet){
        if(pending==null||packet==null||packet.length()>300000)return false;
        try{
            byte[] b=Base64.decode(packet,Base64.NO_WRAP);
            if(pending.size()+b.length>expected)return false;
            pending.write(b,0,b.length);return true;
        }catch(IllegalArgumentException e){return false;}
    }
    @JavascriptInterface public synchronized void abort(){pending=null;}
    @JavascriptInterface public synchronized boolean finish(){
        if(pending==null||pending.size()!=expected)return false;
        byte[] frame=pending.toByteArray();pending=null;
        if((frame[0]&255)!=255||(frame[1]&255)!=216)return false;
        callback.accept(frame);return true;
    }
}
