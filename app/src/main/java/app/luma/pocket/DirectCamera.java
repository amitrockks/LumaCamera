package app.luma.pocket;

import android.Manifest;
import android.app.*;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.*;
import android.util.Size;
import android.view.*;
import android.widget.*;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.*;

/** Independent Camera2 photo path. One SurfaceTexture, no JPEG or audio streams. */
public final class DirectCamera extends Activity implements TextureView.SurfaceTextureListener {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService saver=Executors.newSingleThreadExecutor();
    private PhotoRequest photoRequest;
    private CameraManager manager;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private Surface surface;
    private TextureView texture;
    private View curtain;
    private FrameLayout stage;
    private Button selector, snap, pin, scanQr;
    private View qrGuide;
    private boolean wideQrFrame;
    private Dialog qrReview;
    private boolean scanning;
    private final QrReader qrReader=new QrReader();
    private final Runnable sample=this::sampleQr;
    private TextView status;
    private final ExecutorService reader=Executors.newSingleThreadExecutor();
    private final Deque<CameraPlan> remaining=new ArrayDeque<>();
    private final Map<String,String> results=new HashMap<>();
    private CameraPlan wanted, restore;
    private String pinned, request;
    private int generation, inventory;
    private boolean resumed, opening, ready, saving, choosing, searching;
    private AlertDialog picker;
    private Runnable timeout;

    private int px(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        photoRequest=PhotoRequest.internal(getIntent());
        manager=getSystemService(CameraManager.class);
        scanning=getIntent().getBooleanExtra("scan",false);
        pinned=getIntent().getStringExtra("pinned");
        request=getIntent().getStringExtra("route");
        if(request==null)request=CameraPlan.REAR_SCAN;
        LinearLayout shell=new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);shell.setGravity(Gravity.CENTER_HORIZONTAL);
        shell.setBackgroundColor(LumaViews.BACKGROUND);
        MainActivity.fitWindow(this,shell);setContentView(shell);
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER);header.setPadding(px(12),0,px(12),0);
        shell.addView(header,-1,px(72));
        Button close=LumaViews.button(this,"Back",false);close.setOnClickListener(v->finish());
        header.addView(close,new LinearLayout.LayoutParams(0,px(48),.76f));
        selector=LumaViews.button(this,"Change",false);
        LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,px(48),1f);
        right.leftMargin=px(7); header.addView(selector,right);
        selector.setOnClickListener(v->choose());
        pin=LumaViews.button(this,"Remember",false);
        pin.setEnabled(false);pin.setAlpha(.45f);
        LinearLayout.LayoutParams last=new LinearLayout.LayoutParams(0,px(48),1.25f);
        last.leftMargin=px(7);header.addView(pin,last);
        pin.setOnClickListener(v->{
            if(!ready || wanted==null)return;
            pinned=wanted.key().equals(pinned)?"":wanted.key();
            setResult(RESULT_OK,new Intent().putExtra("id",pinned).putExtra("label",wanted.title()));
            updatePin();
            status.setText(pinned.isEmpty()?"First camera reset to Camera 2 · Back":wanted.title()+" will open first next time.");
        });
        stage=new FrameLayout(this);stage.setBackgroundColor(Color.BLACK);
        shell.addView(stage,new LinearLayout.LayoutParams(-1,0,1f));
        texture=new TextureView(this);texture.setSurfaceTextureListener(this);
        stage.addView(texture,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        curtain=new View(this);curtain.setBackgroundColor(Color.BLACK);stage.addView(curtain,-1,-1);
        qrGuide=new View(this);
        GradientDrawable guide=new GradientDrawable();
        guide.setStroke(px(3),LumaViews.ACCENT);guide.setCornerRadius(px(18));guide.setColor(Color.TRANSPARENT);
        qrGuide.setBackground(guide);qrGuide.setVisibility(View.GONE);
        stage.addView(qrGuide,new FrameLayout.LayoutParams(1,1,Gravity.CENTER));
        status=new TextView(this);status.setTextSize(15);status.setTextColor(0xffd7dbe3);
        status.setLineSpacing(px(2),1f);
        status.setGravity(Gravity.CENTER);status.setPadding(px(12),0,px(12),0);
        shell.addView(status,-1,px(68));
        snap=LumaViews.button(this,"Save photo",true);snap.setEnabled(false);snap.setAlpha(.45f);
        snap.setOnClickListener(v->savePhoto());
        LinearLayout actions=new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);actions.setPadding(px(18),0,px(18),0);
        LinearLayout.LayoutParams bottom=new LinearLayout.LayoutParams(-1,px(54));bottom.bottomMargin=px(22);
        shell.addView(actions,bottom);
        actions.addView(snap,new LinearLayout.LayoutParams(0,px(52),1.15f));
        scanQr=LumaViews.button(this,"Scan QR",false);
        scanQr.setOnClickListener(v->{
            if(!ready||saving)return;
            if(scanning)stopQr();else {scanning=true;startQr();}
        });
        LinearLayout.LayoutParams scanStyle=new LinearLayout.LayoutParams(0,px(52),1f);
        scanStyle.leftMargin=px(10);actions.addView(scanQr,scanStyle);
        if(photoRequest!=null){
            pin.setVisibility(View.GONE);scanQr.setVisibility(View.GONE);snap.setText("Take photo");
        }
        updatePin();
        status.setText("Reading Android camera list…");
    }
    private void updatePin(){
        pin.setText(wanted!=null && wanted.key().equals(pinned)?"Forget":"Remember");
        pin.setTextColor(wanted!=null && wanted.key().equals(pinned)?LumaViews.ACCENT:Color.WHITE);
        pin.setEnabled(ready);pin.setAlpha(ready?1f:.45f);
        snap.setEnabled(ready&&!saving&&!scanning);snap.setAlpha(snap.isEnabled()?1f:.45f);
        scanQr.setEnabled(ready&&!saving);scanQr.setAlpha(scanQr.isEnabled()?1f:.45f);
        scanQr.setText(scanning?"Stop scan":"Scan QR");
        scanQr.setTextColor(scanning?LumaViews.ACCENT:Color.WHITE);
    }
    private void readList(boolean showChooser){
        final int stamp=++inventory;
        reader.execute(()->{
            List<CameraPlan> list=CameraInputs.list(manager);
            ui.post(()->{
                if(stamp!=inventory||!resumed||isFinishing())return;
                entered=true;
                if(list.isEmpty()){
                    choosing=false; status.setText("No Android cameras listed. Tap Change to refresh.");return;
                }
                if(showChooser){show(list);return;}
                select(list,request);
            });
        });
    }
    private void choose(){
        if(choosing || saving)return;
        if(scanning)stopQr();
        choosing=true;
        if(!ready){closeCamera();remaining.clear();restore=null;wanted=null;}
        readList(true);
    }
    private void show(List<CameraPlan> list){
        String[] titles=new String[list.size()+2];
        titles[0]="Find working camera · Back only";
        titles[1]="Find working camera · All inputs";
        for(int i=0;i<list.size();i++){
            CameraPlan a=list.get(i);
            titles[i+2]=a.title()+"  ·  "+a.hint+(a.key().equals(pinned)?"  ·  Saved choice":"")+
                (results.containsKey(a.key())?"  ·  "+results.get(a.key()):"");
        }
        picker=new AlertDialog.Builder(this).setTitle("Android photo mode").setItems(titles,(d,index)->{
            choosing=false;
            select(list,index==0?CameraPlan.REAR_SCAN:index==1?CameraPlan.FULL_SCAN:list.get(index-2).key());
        }).setNegativeButton("Cancel",null).setOnDismissListener(d->{
            choosing=false;picker=null;
            if(!ready && wanted==null)status.setText("Tap Change to select a camera.");
        }).show();
    }
    private void select(List<CameraPlan> list,String key){
        List<CameraPlan> selected=CameraPlan.queue(list,key,pinned);
        if(selected.isEmpty()){
            if(!ready)wanted=null;
            status.setText("This input is unavailable. Tap Change to choose another.");return;
        }
        searching=CameraPlan.REAR_SCAN.equals(key)||CameraPlan.FULL_SCAN.equals(key);
        restore=ready && !searching && !selected.get(0).key().equals(wanted.key())?wanted:null;
        closeCamera();
        request=key;remaining.clear();remaining.addAll(selected);
        next();
    }
    private void next(){
        wanted=remaining.removeFirst();updatePin();
        status.setText("Opening "+wanted.title()+"…");
        int token=generation;
        ui.postDelayed(()->{if(token==generation)open();},320);
    }
    private void closeCamera(){
        ui.removeCallbacks(sample);qrReader.cancel();qrGuide.setVisibility(View.GONE);
        generation++; opening=false;ready=false;
        if(timeout!=null){ui.removeCallbacks(timeout);timeout=null;}
        curtain.setVisibility(View.VISIBLE);updatePin();
        try{if(session!=null)session.close();}catch(RuntimeException ignored){}
        try{if(camera!=null)camera.close();}catch(RuntimeException ignored){}
        if(surface!=null)surface.release();
        session=null;camera=null;surface=null;
    }
    private void fail(int token){
        if(token!=generation)return;
        String name=wanted.title();
        results.put(wanted.key(),"No preview");
        closeCamera();
        if(resumed && !remaining.isEmpty()){next();return;}
        if(resumed && restore!=null){
            remaining.add(restore);restore=null;
            Toast.makeText(this,name+" failed. Returning to your previous camera.",Toast.LENGTH_SHORT).show();
            next();return;
        }
        wanted=null;
        status.setText(searching?"No preview found. Tap Change to select another input.":
            "No preview from "+name+". Tap Change to retry or switch.");
    }
    private void open(){
        if(!resumed||choosing||opening||camera!=null||wanted==null||!texture.isAvailable())return;
        if(stage.getWidth()<1||stage.getHeight()<1){stage.post(this::open);return;}
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){finish();return;}
        final int token=++generation;
        final CameraPlan choice=wanted;
        opening=true;status.setText("Opening "+choice.title()+"…");
        timeout=()->{if(token==generation&&!ready)fail(token);};
        ui.postDelayed(timeout,7800);
        reader.execute(()->{
            try{
                CameraCharacteristics info=CameraInputs.info(manager,choice.sensor==null?choice.parent:choice.sensor);
                if(info==null && choice.sensor!=null)info=CameraInputs.info(manager,choice.parent);
                if(info==null)throw new IllegalStateException();
                StreamConfigurationMap map=info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                Size[] sizes=map.getOutputSizes(SurfaceTexture.class);
                Size size=null;
                for(Size candidate:sizes){
                    if(candidate.getWidth()>1920 || candidate.getHeight()>1440)continue;
                    if(size==null || (long)candidate.getWidth()*candidate.getHeight()>(long)size.getWidth()*size.getHeight())size=candidate;
                }
                final Size best=size==null?sizes[0]:size;
                Integer sensor=info.get(CameraCharacteristics.SENSOR_ORIENTATION);
                boolean swap=sensor==null || sensor%180!=0;
                int[] focusModes=info.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
                ui.post(()->configure(token,choice,best,swap,focusModes));
            }catch(Exception e){ui.post(()->fail(token));}
        });
    }
    private void configure(int token,CameraPlan choice,Size size,boolean swap,int[] focusModes){
        if(token!=generation)return;
        try{
            int w=swap?size.getHeight():size.getWidth(),h=swap?size.getWidth():size.getHeight();
            float fit=Math.min((float)stage.getWidth()/w,(float)stage.getHeight()/h);
            texture.setLayoutParams(new FrameLayout.LayoutParams(Math.round(w*fit),Math.round(h*fit),Gravity.CENTER));
            SurfaceTexture st=texture.getSurfaceTexture();
            st.setDefaultBufferSize(size.getWidth(),size.getHeight());
            surface=new Surface(st);
            CameraDevice.StateCallback callback=new CameraDevice.StateCallback(){
                @Override public void onOpened(CameraDevice d) {
                    if(token!=generation){d.close();return;}
                    camera=d;
                    try{
                        final CaptureRequest.Builder cfg=d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        cfg.addTarget(surface);
                        if(scanning && focusModes!=null)for(int mode:focusModes){
                            if(mode==CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE){
                                cfg.set(CaptureRequest.CONTROL_AF_MODE,mode);break;
                            }
                        }
                        CameraCaptureSession.StateCallback setup=new CameraCaptureSession.StateCallback(){
                            @Override public void onConfigured(CameraCaptureSession s){
                                if(token!=generation){s.close();return;}
                                session=s;
                                try {s.setRepeatingRequest(cfg.build(),null,ui);}
                                catch(Exception failure){fail(token);}
                            }
                            @Override public void onConfigureFailed(CameraCaptureSession s){s.close();fail(token);}
                        };
                        if(choice.sensor==null){
                            d.createCaptureSession(Collections.singletonList(surface),setup,ui);
                        }else{
                            OutputConfiguration out=new OutputConfiguration(surface);
                            out.setPhysicalCameraId(choice.sensor);
                            d.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                                Collections.singletonList(out),getMainExecutor(),setup));
                        }
                    }catch(Exception e){fail(token);}
                }
                @Override public void onDisconnected(CameraDevice d){d.close();fail(token);}
                @Override public void onError(CameraDevice d,int code){d.close();fail(token);}
            };
            reader.execute(()->{
                try{manager.openCamera(choice.parent,callback,ui);}
                catch(Exception e){ui.post(()->fail(token));}
            });
        } catch(Exception e){fail(token);}
    }
    private void startQr(){
        if(!ready || !resumed || !scanning)return;
        updatePin();
        int width=Math.round(.72f*Math.min(texture.getWidth(),texture.getHeight()));
        qrGuide.setLayoutParams(new FrameLayout.LayoutParams(width,width,Gravity.CENTER));
        qrGuide.setVisibility(View.VISIBLE);
        status.setText("Center a QR code inside the yellow frame");
        ui.removeCallbacks(sample);ui.postDelayed(sample,160);
    }
    private void stopQr(){
        scanning=false;qrReader.cancel();ui.removeCallbacks(sample);
        qrGuide.setVisibility(View.GONE);updatePin();
        if(ready)status.setText(wanted.title()+(photoRequest==null?"  ·  Saves the preview frame":"  ·  Review before sending"));
    }
    private void sampleQr(){
        if(!scanning||!resumed||!ready||choosing||!texture.isAvailable())return;
        int w=texture.getWidth(),h=texture.getHeight();
        if(w<=0||h<=0){ui.postDelayed(sample,350);return;}
        wideQrFrame=!wideQrFrame;
        float ratio=Math.min(1f,(wideQrFrame?1920f:1440f)/Math.max(w,h));
        Bitmap full=null,region;
        try{
            full=texture.getBitmap(Math.round(w*ratio),Math.round(h*ratio));
            if(full==null){ui.postDelayed(sample,350);return;}
            int side=Math.max(1,(int)(Math.min(full.getWidth(),full.getHeight())*(wideQrFrame?1f:.92f)));
            region=Bitmap.createBitmap(full,(full.getWidth()-side)/2,(full.getHeight()-side)/2,side,side);
            if(region!=full)full.recycle();
        } catch(RuntimeException error){
            if(full!=null)full.recycle();
            stopQr();status.setText("Couldn’t read the preview. Try a different camera.");return;
        }
        qrReader.bitmap(region,code->{
            if(!scanning||!resumed||!ready||choosing||isFinishing())return;
            if(code==null){ui.postDelayed(sample,280);return;}
            stopQr();
            qrReview=QrReview.show(this,code,()->{scanning=true;startQr();});
            qrReview.setOnDismissListener(d->{if(qrReview==d)qrReview=null;});
        });
    }
    private void savePhoto(){
        if(!ready || saving)return;
        final Bitmap bitmap;
        try{bitmap=texture.getBitmap();}
        catch(RuntimeException e){status.setText("Preview unavailable. Please try again.");return;}
        if(bitmap==null)return;
        saving=true;updatePin();status.setText(photoRequest==null?"Saving photo…":"Preparing preview…");
        saver.execute(()->{
            boolean ok=false;
            Gallery output=new Gallery(getContentResolver());
            byte[] review=null;
            try{
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                if(bitmap.compress(Bitmap.CompressFormat.JPEG,96,bytes)){
                    if(photoRequest!=null)review=bytes.toByteArray();
                    else ok=output.begin("image/jpeg",bytes.size())&&output.write(bytes.toByteArray())&&output.finish();
                }
            }finally{bitmap.recycle();output.abort();}
            final byte[] jpeg=review;
            final boolean saved=ok;
            ui.post(()->{
                saving=false;
                if(photoRequest!=null){
                    if(resumed&&!isDestroyed()){
                        updatePin();status.setText(jpeg==null?"Couldn’t take photo. Try again.":wanted.title());
                        if(jpeg!=null)photoRequest.review(this,saver,jpeg);
                    }
                    return;
                }
                if(!isDestroyed()){if(ready && saved)results.put(wanted.key(),"Photo saved");updatePin();status.setText(saved?"Photo saved in DCIM/Luma":"Couldn’t save. Check available storage.");}
            });
        });
    }
    private boolean entered;
    @Override protected void onResume(){
        super.onResume();resumed=true;
        if(!entered){readList(false);}
        else if(wanted!=null)ui.postDelayed(this::open,300);
    }
    @Override protected void onPause(){
        resumed=false;inventory++;
        if(picker!=null)picker.dismiss();
        choosing=false;
        closeCamera();super.onPause();
    }
    @Override protected void onDestroy(){
        if(qrReview!=null)qrReview.dismiss();qrReader.close();
        if(photoRequest!=null)photoRequest.close();
        reader.shutdownNow();saver.shutdown();ui.removeCallbacksAndMessages(null);super.onDestroy();
    }
    @Override public void onSurfaceTextureAvailable(SurfaceTexture st,int w,int h){ui.postDelayed(this::open,300);}
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st,int w,int h){}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st){closeCamera();return true;}
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st){
        if(session!=null&&!ready && resumed) {
            opening=false;ready=true;curtain.setVisibility(View.GONE);
            remaining.clear();restore=null;searching=false;
            results.put(wanted.key(),"Preview");
            status.setText(wanted.title()+(photoRequest==null?"  ·  Saves the preview frame":"  ·  Review before sending"));
            if(scanning)startQr();
            updatePin();
        }
    }
}
