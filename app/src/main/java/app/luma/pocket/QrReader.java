package app.luma.pocket;

import android.content.ContentResolver;
import android.graphics.*;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Each activity has its own worker. Callbacks are delivered only for the active scan. */
final class QrReader {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService work=Executors.newSingleThreadExecutor();
    private int epoch;
    private boolean occupied;

    void cancel(){epoch++;occupied=false;}
    void close(){cancel();work.shutdown();}

    private static QrCode decode(Bitmap b){
        if(b==null)return null;
        try{
            int w=b.getWidth(), h=b.getHeight();
            if(w>2048 || h>2048)return null;
            int[] rgb=new int[w*h];
            b.getPixels(rgb,0,w,0,0,w,h);
            return QrCode.read(rgb,w,h);
        }finally{b.recycle();}
    }

    private void run(Callable<Bitmap> frame, Consumer<QrCode> callback){
        final int token=epoch;
        work.execute(()->{
            QrCode found=null;
            try{found=decode(frame.call());}catch(Exception badImage){ /* Unreadable or permission revoked. */ }
            final QrCode result=found;
            ui.post(()->{
                if(token==epoch)callback.accept(result);
            });
        });
    }

    void jpeg(String encoded,Consumer<QrCode> callback){
        if(encoded==null || encoded.length()>700000 || occupied || work.isShutdown()){
            callback.accept(null);return;
        }
        occupied=true;
        run(()->{
            byte[] data=Base64.decode(encoded,Base64.NO_WRAP);
            BitmapFactory.Options options=new BitmapFactory.Options();
            options.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(data,0,data.length,options);
            if(options.outWidth>768||options.outHeight>768||options.outHeight<=0||options.outWidth<=0)return null;
            options.inJustDecodeBounds=false;
            return BitmapFactory.decodeByteArray(data,0,data.length,options);
        },result->{occupied=false;callback.accept(result);});
    }
    void bitmap(Bitmap bitmap,Consumer<QrCode> callback){run(()->bitmap,callback);}
    void image(ContentResolver resolver,Uri uri,Consumer<QrCode> callback){
        run(()->{
            if(uri==null || !"content".equals(uri.getScheme()))return null;
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,uri),(decoder,info,source)->{
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                int max=Math.max(w,h);
                if(max>1920)decoder.setTargetSize(Math.max(1,(int)(1920.0*w/max)),Math.max(1,(int)(1920.0*h/max)));
            });
        },callback);
    }
}
