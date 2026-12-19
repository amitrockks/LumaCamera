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
    private volatile int epoch;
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
        if(encoded==null || encoded.length()>1400000 || occupied || work.isShutdown()){
            callback.accept(null);return;
        }
        occupied=true;
        run(()->{
            byte[] data=Base64.decode(encoded,Base64.NO_WRAP);
            BitmapFactory.Options options=new BitmapFactory.Options();
            options.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(data,0,data.length,options);
            if(options.outWidth>1024||options.outHeight>1024||options.outHeight<=0||options.outWidth<=0)return null;
            options.inJustDecodeBounds=false;
            return BitmapFactory.decodeByteArray(data,0,data.length,options);
        },result->{occupied=false;callback.accept(result);});
    }
    void bitmap(Bitmap bitmap,Consumer<QrCode> callback){run(()->bitmap,callback);}
    static final class Photo {
        QrCode code;
        Bitmap preview;
        boolean opened;
        int width,height;
    }

    // Decode the selected region in oriented image coordinates. Never allocate
    // a full camera-resolution RGB array just to inspect a small code.
    private static Bitmap load(ContentResolver resolver,Uri uri,int limit,float x,float y,float fraction,Photo result) throws Exception {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,uri),(decoder,info,source)->{
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            result.width=w;result.height=h;
            double scale=Math.min(1.0,(double)limit/Math.max(w,h));
            int tw=Math.max(1,(int)Math.round(w*scale)),th=Math.max(1,(int)Math.round(h*scale));
            decoder.setTargetSize(tw,th);
            if(fraction>0){
                int side=Math.max(1,Math.min(1600,Math.round(Math.min(tw,th)*fraction)));
                int left=Math.max(0,Math.min(tw-side,Math.round(x*tw-side/2f)));
                int top=Math.max(0,Math.min(th-side,Math.round(y*th-side/2f)));
                decoder.setCrop(new Rect(left,top,left+side,top+side));
            }
        });
    }

    void image(ContentResolver resolver,Uri uri,float x,float y,Consumer<Photo> callback){
        cancel();
        final int token=epoch;
        work.execute(()->{
            Photo result=new Photo();
            try{
                if(uri==null||!"content".equals(uri.getScheme()))throw new IllegalArgumentException();
                boolean manual=x>=0;
                int last=0;
                for(int limit:manual?new int[]{3840,2400,1600}:new int[]{1920,1600,1280,960}){
                    if(token!=epoch)return;
                    if(last!=0 && Math.max(result.width,result.height)<=limit)continue;
                    Bitmap b=load(resolver,uri,limit,x,y,manual?.55f:0f,result);
                    result.opened=true;
                    last=limit;
                    result.code=decode(b);
                    if(result.code!=null)break;
                }
                if(manual && result.code==null && token==epoch)
                    result.code=decode(load(resolver,uri,2048,x,y,.90f,result));
                if(!manual && result.code==null && token==epoch)
                    result.preview=load(resolver,uri,1080,0,0,0,result);
            }catch(Exception unavailable){ /* Report file access separately from detection. */ }
            ui.post(()->{
                if(token==epoch)callback.accept(result);
                else if(result.preview!=null)result.preview.recycle();
            });
        });
    }
}
