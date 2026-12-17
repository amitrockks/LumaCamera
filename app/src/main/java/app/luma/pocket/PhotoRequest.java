package app.luma.pocket;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.net.Uri;
import android.os.Process;
import android.provider.MediaStore;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.concurrent.Executor;

/** A single, user-confirmed still photo. No incoming Intent is ever forwarded. */
final class PhotoRequest {
    private final String caller;
    private final boolean pick;
    private final Uri output;
    private boolean busy;
    private AlertDialog review;

    private PhotoRequest(String caller,boolean pick,Uri output){
        this.caller=caller; this.pick=pick; this.output=output;
    }

    static PhotoRequest read(Activity owner) {
        Intent in=owner.getIntent();
        String caller=owner.getCallingPackage();
        if(caller==null)throw new IllegalArgumentException();
        if(Intent.ACTION_GET_CONTENT.equals(in.getAction())){
            String type=in.getType();
            if(!"image/jpeg".equals(type)&&!"image/*".equals(type)&&!"*/*".equals(type))
                throw new IllegalArgumentException();
            return new PhotoRequest(caller,true,null);
        }
        if(!MediaStore.ACTION_IMAGE_CAPTURE.equals(in.getAction()))throw new IllegalArgumentException();
        Uri target=in.getParcelableExtra(MediaStore.EXTRA_OUTPUT);
        if(target==null && in.hasExtra(MediaStore.EXTRA_OUTPUT))throw new IllegalArgumentException();
        if(target==null && in.getClipData()!=null) {
            target=in.getClipData().getItemAt(0).getUri();
            if(target==null)throw new IllegalArgumentException();
        }
        if(target!=null&&!granted(owner,target))throw new SecurityException();
        return new PhotoRequest(caller,false,target);
    }
    private static boolean granted(Activity a,Uri uri){
        return "content".equals(uri.getScheme()) && uri.getAuthority()!=null &&
            a.checkUriPermission(uri,Process.myPid(),Process.myUid(),
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION)==PackageManager.PERMISSION_GRANTED;
    }

    // Only DirectCamera (not exported) consumes this internal request.
    void attach(Intent i){
        i.putExtra("requestCaller",caller).putExtra("pick",pick).putExtra("destination",output);
    }
    static PhotoRequest internal(Intent i){
        String caller=i.getStringExtra("requestCaller");
        return caller==null?null:new PhotoRequest(caller,i.getBooleanExtra("pick",false),
            i.getParcelableExtra("destination"));
    }
    boolean writing(){return busy;}
    void close(){if(review!=null)review.dismiss();}

    void review(Activity a,Executor worker,byte[] jpeg){
        if(busy || a.isFinishing() || a.isDestroyed() || (review!=null && review.isShowing()))return;
        boolean small=!pick && output==null;
        Bitmap preview;
        try {
            preview=ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(jpeg)),(decoder,info,src)->{
                int edge=Math.max(info.getSize().getWidth(),info.getSize().getHeight());
                int limit=small?256:1000;
                if(edge>limit)decoder.setTargetSize(Math.max(1,info.getSize().getWidth()*limit/edge),Math.max(1,info.getSize().getHeight()*limit/edge));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        }catch(Exception e){
            Toast.makeText(a,"Couldn’t preview photo. Try again.",Toast.LENGTH_LONG).show();return;
        }
        ImageView image=new ImageView(a);
        image.setImageBitmap(preview);image.setAdjustViewBounds(true);
        image.setMaxHeight(a.getResources().getDisplayMetrics().heightPixels/3);
        String action=pick?"Save & return":small?"Send thumbnail":"Use photo";
        String note=pick?"Save this photo to DCIM/Luma and share it with ":
            small?"Return a small preview to ":"Send this photo to ";
        review=new AlertDialog.Builder(a).setTitle(action+"?").setMessage(note+caller+"?")
            .setView(image).setNegativeButton("Retake",null).setPositiveButton(action,null).show();
        Button confirm=review.getButton(AlertDialog.BUTTON_POSITIVE);
        confirm.setFilterTouchesWhenObscured(true);
        confirm.setOnClickListener(v->{
            if(busy)return;
            if(small){
                a.setResult(Activity.RESULT_OK,new Intent().putExtra("data",preview));
                a.finish();return;
            }
            busy=true;confirm.setEnabled(false);
            review.setCancelable(false);
            review.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            worker.execute(()->{
                Intent result=new Intent();
                boolean ok=false;
                try {
                    if(pick){
                        Gallery g=new Gallery(a.getContentResolver());
                        if(!g.begin("image/jpeg",jpeg.length)||!g.write(jpeg)||!g.finish())throw new IOException();
                        result.setDataAndType(g.lastSaved(),"image/jpeg")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    }else{
                        if(!granted(a,output))throw new SecurityException();
                        try(OutputStream stream=a.getContentResolver().openOutputStream(output,"wt")){
                            if(stream==null)throw new IOException();
                            stream.write(jpeg);
                        }
                    }
                    ok=true;
                }catch(Exception ignored){}
                boolean success=ok;
                a.runOnUiThread(()->{
                    if(a.isDestroyed()||a.isFinishing())return;
                    busy=false;
                    if(success){a.setResult(Activity.RESULT_OK,result);a.finish();}
                    else {
                        review.dismiss();
                        Toast.makeText(a,"Couldn’t return photo. Check storage or cancel and try Share.",Toast.LENGTH_LONG).show();
                    }
                });
            });
        });
    }
}
