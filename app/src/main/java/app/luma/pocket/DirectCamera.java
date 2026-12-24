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

/** Independent Camera2 photo path. Preview first, optional JPEG output. */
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
        tilt=new OrientationEventListener(this){
            @Override public void onOrientationChanged(int angle){
                if(angle!=ORIENTATION_UNKNOWN)deviceAngle=angle;
            }
        };
        texture=new TextureView(this);texture.setSurfaceTextureListener(this);
        stage.addView(texture,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        curtain=new View(this);curtain.setBackgroundColor(Color.BLACK);stage.addView(curtain,-1,-1);
        qrGuide=new View(this);
        GradientDrawable guide=new GradientDrawable();
        guide.setStroke(px(3),LumaViews.ACCENT);guide.setCornerRadius(px(18));guide.setColor(Color.TRANSPARENT);
        qrGuide.setBackground(guide);qrGuide.setVisibility(View.GONE);
        stage.addView(qrGuide,new FrameLayout.LayoutParams(1,1,Gravity.CENTER));
        grid=new View(this){
            final Paint pen=new Paint();
            @Override protected void onDraw(Canvas c){
                pen.setColor(0x90ffffff);pen.setStrokeWidth(px(1));
                for(int n=1;n<=2;n++){
                    float x=getWidth()*n/3f,y=getHeight()*n/3f;
                    c.drawLine(x,0,x,getHeight(),pen);c.drawLine(0,y,getWidth(),y,pen);
                }
            }
        };
        stage.addView(grid,new FrameLayout.LayoutParams(1,1,Gravity.CENTER));
        texture.setOnTouchListener((view,event)->{
            if(event.getActionMasked()==MotionEvent.ACTION_UP)detailAt(event.getX(),event.getY());
            return true;
        });
        status=new TextView(this);status.setTextSize(15);status.setTextColor(0xffd7dbe3);
        status.setLineSpacing(px(2),1f);
        status.setGravity(Gravity.CENTER);status.setPadding(px(12),0,px(12),0);
        quality=LumaViews.button(this,"Lens & quality",false);
        quality.setOnClickListener(v->options());
        controls=LumaViews.button(this,"Controls",false);
        controls.setOnClickListener(v->showControls());
        if(photoRequest==null){
            LinearLayout bar=new LinearLayout(this);bar.setPadding(px(14),0,px(14),0);
            bar.addView(quality,new LinearLayout.LayoutParams(0,px(48),2));
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,px(48),1);
            size.leftMargin=px(6);bar.addView(controls,size);shell.addView(bar,-1,px(48));
        }
        shell.addView(status,-1,px(68));
        snap=LumaViews.button(this,"Save photo",true);snap.setEnabled(false);snap.setAlpha(.45f);
        snap.setOnClickListener(v->shutter());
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
        selector.setEnabled(!saving&&count==0);
        grid.setVisibility(ready&&gridOn&&!scanning?View.VISIBLE:View.GONE);
        controls.setEnabled(ready&&!saving&&!scanning&&count==0);
        if(photoRequest==null)snap.setText(count>0?"Cancel "+count+" s":delay>0?"Photo · "+delay+" s":"Save photo");
        quality.setEnabled(controls.isEnabled());
        quality.setText("Lens & quality  ·  "+modes[mode]);
        pin.setText(wanted!=null && wanted.key().equals(pinned)?"Forget":"Remember");
        pin.setTextColor(wanted!=null && wanted.key().equals(pinned)?LumaViews.ACCENT:Color.WHITE);
        pin.setEnabled(ready);pin.setAlpha(ready?1f:.45f);
        snap.setEnabled(ready&&!saving&&!scanning);snap.setAlpha(snap.isEnabled()?1f:.45f);
        scanQr.setEnabled(ready&&!saving&&count==0);scanQr.setAlpha(scanQr.isEnabled()?1f:.45f);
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
        mode=PREVIEW;
        searching=CameraPlan.REAR_SCAN.equals(key)||CameraPlan.FULL_SCAN.equals(key);
        restore=ready && !searching && !selected.get(0).key().equals(wanted.key())?wanted:null;
        closeCamera();
        request=key;remaining.clear();remaining.addAll(selected);
        next();
    }
    private void next(){
        wanted=remaining.removeFirst();loadSettings();updatePin();
        status.setText("Opening "+wanted.title()+"…");
        int token=generation;
        ui.postDelayed(()->{if(token==generation)open();},320);
    }
    private void closeCamera(){
        ui.removeCallbacks(tick);count=0;previewRequest=null;
        ui.removeCallbacks(hdrFire);ui.removeCallbacks(hdrLost);hdrShots=null;
        ui.removeCallbacks(sample);qrReader.cancel();qrGuide.setVisibility(View.GONE);
        if(stillTimeout!=null)ui.removeCallbacks(stillTimeout);
        if(backup!=null){backup.recycle();backup=null;saving=false;}
        generation++; opening=false;ready=false;
        if(timeout!=null){ui.removeCallbacks(timeout);timeout=null;}
        curtain.setVisibility(View.VISIBLE);updatePin();
        try{if(session!=null)session.close();}catch(RuntimeException ignored){}
        try{if(camera!=null)camera.close();}catch(RuntimeException ignored){}
        if(jpegReader!=null){jpegReader.close();jpegReader=null;}
        if(surface!=null)surface.release();
        session=null;camera=null;surface=null;
    }
    private void fail(int token){
        if(token!=generation)return;
        if(full()&&resumed){
            Bitmap pending=backup;backup=null;
            mode=PREVIEW;remember();closeCamera();
            if(pending!=null)writePhoto(pending,null,false);
            Toast.makeText(this,"Still capture unavailable. Returning to preview.",Toast.LENGTH_LONG).show();
            ui.postDelayed(this::open,320);return;
        }
        if((zoom!=1||ev!=0)&&resumed){
            zoom=1;ev=0;remember();closeCamera();ui.postDelayed(this::open,320);return;
        }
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
                boolean parentInfo=info==null;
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
                Size max=null;
                String description="Camera details unavailable";
                try{
                    Size[] outputs=map.getOutputSizes(ImageFormat.JPEG);
                    if(outputs!=null)for(Size candidate:outputs)
                        if(max==null||(long)candidate.getWidth()*candidate.getHeight()>(long)max.getWidth()*max.getHeight())max=candidate;
                    description=describe(info,max,best,parentInfo);
                }catch(RuntimeException unavailable){ /* Keep preview usable. */ }
                final CameraCharacteristics caps=info;
                final Size largest=max;
                final String details=description;
                ui.post(()->{
                    if(token!=generation)return;
                    jpegSize=largest;specs=details;
                    sensorRotation=sensor==null?0:sensor;
                    limits(caps);
                    if(jpegSize==null&&full())mode=PREVIEW;
                    configure(token,choice,best,swap,focusModes);
                });
            }catch(Exception e){ui.post(()->fail(token));}
        });
    }
    private void configure(int token,CameraPlan choice,Size size,boolean swap,int[] focusModes){
        if(token!=generation)return;
        try{
            int w=swap?size.getHeight():size.getWidth(),h=swap?size.getWidth():size.getHeight();
            float fit=Math.min((float)stage.getWidth()/w,(float)stage.getHeight()/h);
            texture.setLayoutParams(new FrameLayout.LayoutParams(Math.round(w*fit),Math.round(h*fit),Gravity.CENTER));
            grid.setLayoutParams(new FrameLayout.LayoutParams(Math.round(w*fit),Math.round(h*fit),Gravity.CENTER));
            SurfaceTexture st=texture.getSurfaceTexture();
            st.setDefaultBufferSize(size.getWidth(),size.getHeight());
            surface=new Surface(st);
            CameraDevice.StateCallback callback=new CameraDevice.StateCallback(){
                @Override public void onOpened(CameraDevice d) {
                    if(token!=generation){d.close();return;}
                    camera=d;
                    try{
                        final CaptureRequest.Builder cfg=d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        cfg.addTarget(surface);previewRequest=cfg;applyControls(cfg);
                        if((scanning||full()) && focusModes!=null)for(int mode:focusModes){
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
                        List<Surface> targets=new ArrayList<>();
                        targets.add(surface);
                        if(full()){
                            jpegReader=android.media.ImageReader.newInstance(jpegSize.getWidth(),jpegSize.getHeight(),ImageFormat.JPEG,2);
                            jpegReader.setOnImageAvailableListener(DirectCamera.this::receive,ui);
                            targets.add(jpegReader.getSurface());
                        }
                        if(choice.sensor==null)d.createCaptureSession(targets,setup,ui);
                        else{
                            List<OutputConfiguration> outputs=new ArrayList<>();
                            for(Surface target:targets){
                                OutputConfiguration out=new OutputConfiguration(target);
                                out.setPhysicalCameraId(choice.sensor);outputs.add(out);
                            }
                            d.createCaptureSession(new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                                outputs,getMainExecutor(),setup));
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
        if(ready)status.setText(summary());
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
    private static final int PREVIEW=0,FULL=1,ENHANCE=2;
    private final String[] modes={"Preview","Original JPEG","Best of 3 previews","Natural","Enhanced","Document","HDR","LowLight"};
    private static final int HDR=6,LOW=7;
    private int mode,sensorRotation,deviceAngle,shotAngle;
    private OrientationEventListener tilt;
    private boolean fixed,gridOn,keepOriginal;
    private float zoom=1,maxZoom=1;
    private int delay,flash,ev,evMin,evMax,count;
    private float evStep;
    private Rect active;
    private CaptureRequest.Builder previewRequest;
    private final List<Integer> flashValues=new ArrayList<>();
    private Button controls;
    private View grid;
    private boolean full(){return mode==FULL||mode>=3;}
    private android.content.SharedPreferences prefs(){return getSharedPreferences("lens."+wanted.key(),MODE_PRIVATE);}
    private void remember(){
        if(photoRequest!=null||wanted==null||scanning)return;
        prefs().edit().putInt("mode",mode).putFloat("zoom",zoom).putInt("delay",delay)
            .putInt("flash",flash).putInt("ev",ev).putBoolean("grid",gridOn).putBoolean("both",keepOriginal).apply();
    }
    private void loadSettings(){
        android.content.SharedPreferences p=prefs();
        boolean defaults=photoRequest!=null||scanning||searching;
        mode=defaults?PREVIEW:p.getInt("mode",PREVIEW);
        zoom=defaults?1:p.getFloat("zoom",1);
        flash=defaults?0:p.getInt("flash",0);
        ev=defaults?0:p.getInt("ev",0);
        delay=defaults?0:p.getInt("delay",0);
        gridOn=!defaults&&p.getBoolean("grid",false);
        keepOriginal=!defaults&&p.getBoolean("both",false);
    }
    private void limits(CameraCharacteristics info){
        Float distance=info.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        fixed=distance!=null&&distance==0;
        active=info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        Float max=info.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
        maxZoom=active==null||max==null?1:Math.min(8f,max);
        zoom=Math.max(1,Math.min(maxZoom,zoom));
        android.util.Range<Integer> bounds=info.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
        android.util.Rational step=info.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
        evStep=step==null?0:step.floatValue();
        evMin=bounds==null||evStep<=0?0:bounds.getLower();
        evMax=bounds==null||evStep<=0?0:bounds.getUpper();
        ev=Math.max(evMin,Math.min(ev,evMax));
        flashValues.clear();flashValues.add(0);
        int[] ae=info.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES);
        if(Boolean.TRUE.equals(info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))&&ae!=null){
            for(int m:ae)if(m==CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH||m==CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH)flashValues.add(m);
        }
        if(!flashValues.contains(flash))flash=0;
        if(mode==HDR&&evMax==evMin)mode=PREVIEW;
    }
    private void applyControls(CaptureRequest.Builder b){
        if(active!=null&&maxZoom>1){
            int dx=(int)((active.width()-active.width()/zoom)/2);
            int dy=(int)((active.height()-active.height()/zoom)/2);
            Rect crop=new Rect(active);crop.inset(dx,dy);
            b.set(CaptureRequest.SCALER_CROP_REGION,zoom==1?null:crop);
        }
        if(evMax>evMin)b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,ev==0?null:ev);
    }
    private Spinner selectControl(LinearLayout panel,String label,String[] labels,int index){
        TextView title=new TextView(this);title.setText(label);title.setTextSize(15);
        title.setPadding(0,px(10),0,0);panel.addView(title);
        Spinner s=new Spinner(this);
        s.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,labels));
        s.setSelection(Math.max(0,index));panel.addView(s,-1,px(48));return s;
    }
    private void showControls(){
        if(!ready||saving||scanning||count>0)return;
        int stamp=generation;
        ScrollView scroll=new ScrollView(this);
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(20),0,px(20),px(8));scroll.addView(panel);
        String[] labels={"Preview · Recovery","Original · Full JPEG","Best of 3 · Preview","Natural · Full JPEG","Enhanced · Full JPEG","Document · Full JPEG","HDR · 3 shots","Low light · 4 shots"};
        Spinner qualityChoice=selectControl(panel,"Photo mode",labels,mode);
        List<Float> steps=new ArrayList<>();
        for(float z:new float[]{1,1.5f,2,4,8})if(z<=maxZoom)steps.add(z);
        String[] zoomLabels=new String[steps.size()];
        for(int i=0;i<steps.size();i++)zoomLabels[i]=steps.get(i)+"×";
        Spinner scale=selectControl(panel,"Digital zoom",zoomLabels,steps.indexOf(zoom));
        Integer[] durations={0,3,5,10};
        Spinner timer=selectControl(panel,"Timer",new String[]{"Off","3 seconds","5 seconds","10 seconds"},Arrays.asList(durations).indexOf(delay));
        String[] bulbs=new String[flashValues.size()];
        for(int i=0;i<bulbs.length;i++)bulbs[i]=i==0?"Off":flashValues.get(i)==CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH?"Auto":"On";
        Spinner light=selectControl(panel,"Flash · Full JPEG modes only",bulbs,flashValues.indexOf(flash));
        TextView value=new TextView(this);panel.addView(value);
        SeekBar exposure=new SeekBar(this);exposure.setMax(evMax-evMin);exposure.setEnabled(evMax>evMin);
        exposure.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
            public void onProgressChanged(SeekBar b,int n,boolean user){value.setText(String.format(Locale.US,"Exposure  %+.2f EV",(n+evMin)*evStep));}
        });
        exposure.setProgress(ev-evMin);
        value.setText(evMax==evMin?"Exposure control unavailable":String.format(Locale.US,"Exposure  %+.2f EV",ev*evStep));
        panel.addView(exposure,-1,px(48));
        CheckBox lines=new CheckBox(this);lines.setText("Show thirds grid");lines.setChecked(gridOn);panel.addView(lines);
        CheckBox both=new CheckBox(this);both.setText("Also save original with Natural, Enhanced, Document, HDR or Low light");both.setChecked(keepOriginal);panel.addView(both);
        new AlertDialog.Builder(this).setTitle("Photo controls").setView(scroll).setNegativeButton("Cancel",null)
            .setPositiveButton("Apply",(dialog,which)->{
                if(!ready||stamp!=generation||saving)return;
                int index=qualityChoice.getSelectedItemPosition();
                if(index!=PREVIEW&&index!=ENHANCE&&jpegSize==null){status.setText("Full JPEG unavailable. Choose Preview.");return;}
                if(index==HDR&&evMax==evMin){status.setText("HDR needs exposure control, which this lens doesn’t report.");return;}
                boolean before=full();mode=index;
                zoom=steps.get(scale.getSelectedItemPosition());delay=durations[timer.getSelectedItemPosition()];
                flash=flashValues.get(light.getSelectedItemPosition());ev=exposure.getProgress()+evMin;
                gridOn=lines.isChecked();keepOriginal=both.isChecked();remember();
                if(before!=full()){closeCamera();status.setText("Opening "+modes[mode]+"…");open();return;}
                try{
                    applyControls(previewRequest);
                    session.setRepeatingRequest(previewRequest.build(),null,ui);
                    updatePin();status.setText(summary());
                }catch(Exception error){zoom=1;ev=0;remember();closeCamera();open();}
            }).show();
    }
    private void options(){
        if(!ready||saving||scanning)return;
        new AlertDialog.Builder(this).setTitle(wanted.title()+" · Lens details")
            .setMessage(specs+"\n\n"+(fixed?"Tap the preview to check detail. Focus is fixed.":"Tap the preview to check detail.")+
                "\nNatural, Enhanced and Document process one full JPEG. Best of 3 compares preview frames.\nHDR merges three exposures. Low light averages four to reduce grain. Neither uses flash; hold still.")
            .setPositiveButton("Photo controls",(d,w)->showControls()).setNegativeButton("Close",null).show();
    }
    private final Runnable tick=new Runnable(){
        public void run(){
            if(!ready||!resumed||count<1)return;
            count--;updatePin();
            if(count==0)savePhoto();
            else{status.setText("Photo in "+count+" s");ui.postDelayed(this,1000);}
        }
    };
    private void shutter(){
        if(count>0){count=0;ui.removeCallbacks(tick);updatePin();status.setText(summary());return;}
        if(delay==0){savePhoto();return;}
        count=delay;updatePin();status.setText("Photo in "+count+" s");ui.postDelayed(tick,1000);
    }
    private void detailAt(float x,float y){
        if(!ready||scanning||saving||count>0||photoRequest!=null)return;
        int w=texture.getWidth(),h=texture.getHeight();
        Bitmap sample=texture.getBitmap(Math.min(w,640),Math.min(h,800));
        if(sample==null)return;
        try{
            int side=Math.min(100,Math.min(sample.getWidth(),sample.getHeight()));
            int left=Math.max(0,Math.min(sample.getWidth()-side,(int)(x*sample.getWidth()/w)-side/2));
            int top=Math.max(0,Math.min(sample.getHeight()-side,(int)(y*sample.getHeight()/h)-side/2));
            int[] rgb=new int[side*side];sample.getPixels(rgb,0,side,left,top,side,side);
            long score=PhotoDetail.score(rgb,side,side)*9/(side*side);
            status.setText((fixed?"Fixed focus · ":"")+(score>480?"Clear edges detected":score>110?"Hold steady and tap again":"Low detail. Try more light or step back."));
        }finally{sample.recycle();}
    }
    private String specs="";
    private Size jpegSize;
    private android.media.ImageReader jpegReader;
    private Bitmap backup;
    private Runnable stillTimeout;
    private Button quality;
    private String summary(){
        return wanted.title()+" · "+(photoRequest!=null?"Review before sending":modes[mode]);
    }
    private static String describe(CameraCharacteristics c,Size jpeg,Size preview,boolean parent){
        Float distance=c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        float[] f=c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        float[] a=c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);
        android.util.SizeF sensor=c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        String focus=distance==null?"Unknown":distance==0?"Fixed focus":"Adjustable";
        int[] af=c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        boolean auto=false;
        if(af!=null)for(int v:af)if(v>=1&&v<=4)auto=true;
        String lens=f==null||f.length==0?"Unknown":Arrays.toString(f)+" mm";
        if(sensor!=null&&f!=null&&f.length==1&&f[0]>0){
            double angle=Math.toDegrees(2*Math.atan(Math.hypot(sensor.getWidth(),sensor.getHeight())/(2*f[0])));
            lens+=" · ~"+Math.round(angle)+"° diagonal"+(angle>=100?" (ultra-wide estimate)":"");
        }
        return (parent?"Camera group metadata only\n":"")+"Focus  ·  "+focus+"\nAutofocus  ·  "+(af==null?"Unknown":auto?"Supported":"Unavailable")+
            "\nLens  ·  "+lens+"\nAperture  ·  "+(a==null||a.length==0?"Unknown":"f/"+a[0])+
            "\nFlash  ·  "+(Boolean.TRUE.equals(c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))?"Available":"Not reported")+
            "\nPreview stream  ·  "+preview+"\nMax JPEG  ·  "+(jpeg==null?"Unavailable":jpeg+" ("+String.format(Locale.US,"%.1f MP",jpeg.getWidth()*(double)jpeg.getHeight()/1e6)+")");
    }
    private void still(){
        try{backup=texture.getBitmap();}catch(RuntimeException ignored){}
        if(backup==null){status.setText("Wait for a preview and try again.");return;}
        saving=true;updatePin();status.setText("Capturing "+jpegSize+"…");
        final int token=generation;
        stillTimeout=()->{if(token==generation)finishStill(null);};
        ui.postDelayed(stillTimeout,4500);
        try{
            CaptureRequest.Builder request=camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            request.addTarget(jpegReader.getSurface());
            applyControls(request);
            if(flash!=0)request.set(CaptureRequest.CONTROL_AE_MODE,flash);
            request.set(CaptureRequest.JPEG_ORIENTATION,PhotoDetail.rotation(sensorRotation,shotAngle,CameraPlan.FRONT.equals(wanted.facing)));
            request.set(CaptureRequest.JPEG_QUALITY,(byte)96);
            session.capture(request.build(),null,ui);
        }catch(Exception failure){finishStill(null);}
    }
    private void receive(android.media.ImageReader source){
        if(source!=jpegReader)return;
        if(hdrShots!=null){receiveHdr(source);return;}
        byte[] data=null;
        try(android.media.Image image=source.acquireLatestImage()){
            if(image==null||backup==null)return;
            java.nio.ByteBuffer buffer=image.getPlanes()[0].getBuffer();
            if(buffer.remaining()>0 && buffer.remaining()<=48*1024*1024){
                data=new byte[buffer.remaining()];buffer.get(data);
            }
        }catch(RuntimeException ignored){}
        finishStill(data);
    }
    private void finishStill(byte[] data){
        if(backup==null)return;
        ui.removeCallbacks(stillTimeout);
        Bitmap fallback=backup;backup=null;
        if(data==null){
            mode=PREVIEW;remember();closeCamera();if(resumed)ui.postDelayed(this::open,320);
        }
        writePhoto(fallback,data,false);
    }
    // HDR and Low light take one still at a time, after the preview has settled on each exposure.
    private List<byte[]> hdrShots;
    private int[] hdrSteps;
    private int hdrSettled;
    private boolean stacking; // Same exposure for every shot (Low light).
    private boolean hdrArmed;
    private final Runnable hdrFire=this::fireHdr;
    private final Runnable hdrLost=this::endHdr;
    private void startHdr(){
        try{backup=texture.getBitmap();}catch(RuntimeException ignored){}
        if(backup==null){status.setText("Wait for a preview and try again.");return;}
        saving=true;updatePin();
        // Normal first, so there is always a usable photo. Then darker and brighter.
        stacking=mode==LOW;
        List<Integer> steps=new ArrayList<>();
        steps.add(ev);
        if(stacking)for(int i=0;i<3;i++)steps.add(ev);
        else for(float stops:new float[]{-2f,1.5f}){
            int value=Math.max(evMin,Math.min(evMax,ev+Math.round(stops/evStep)));
            if(!steps.contains(value))steps.add(value);
        }
        hdrSteps=new int[steps.size()];
        for(int i=0;i<hdrSteps.length;i++)hdrSteps[i]=steps.get(i);
        hdrShots=new ArrayList<>();
        meterHdr();
    }
    private void meterHdr(){
        final int token=generation,index=hdrShots.size(),target=hdrSteps[index];
        status.setText((stacking?"Low light ":"HDR ")+(index+1)+" of "+hdrSteps.length+" · hold still");
        hdrSettled=0;hdrArmed=true;
        try{
            previewRequest.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,target);
            if(index>0)previewRequest.set(CaptureRequest.CONTROL_AWB_LOCK,true);
            if(index>0&&stacking)previewRequest.set(CaptureRequest.CONTROL_AE_LOCK,true);
            session.setRepeatingRequest(previewRequest.build(),new CameraCaptureSession.CaptureCallback(){
                @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest r,TotalCaptureResult result){
                    if(token!=generation||hdrShots==null||hdrShots.size()!=index||!hdrArmed)return;
                    Integer applied=result.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION);
                    Integer state=result.get(CaptureResult.CONTROL_AE_STATE);
                    boolean stable=(applied==null||applied==target)&&(state==null||
                        state==CaptureResult.CONTROL_AE_STATE_CONVERGED||state==CaptureResult.CONTROL_AE_STATE_LOCKED||state==CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED);
                    if(stable&&++hdrSettled==4){ui.removeCallbacks(hdrFire);ui.post(hdrFire);}
                }
            },ui);
            // Some drivers never report convergence at the ends of the range.
            ui.postDelayed(hdrFire,1500);
        }catch(Exception failure){endHdr();}
    }
    private void fireHdr(){
        if(hdrShots==null||!hdrArmed||!ready)return;
        hdrArmed=false;ui.removeCallbacks(hdrFire);
        try{
            CaptureRequest.Builder shot=camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            shot.addTarget(jpegReader.getSurface());
            applyControls(shot);
            shot.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,hdrSteps[hdrShots.size()]);
            if(hdrShots.size()>0)shot.set(CaptureRequest.CONTROL_AWB_LOCK,true);
            if(hdrShots.size()>0&&stacking)shot.set(CaptureRequest.CONTROL_AE_LOCK,true);
            shot.set(CaptureRequest.JPEG_ORIENTATION,PhotoDetail.rotation(sensorRotation,shotAngle,CameraPlan.FRONT.equals(wanted.facing)));
            shot.set(CaptureRequest.JPEG_QUALITY,(byte)96);
            session.capture(shot.build(),null,ui);
            ui.postDelayed(hdrLost,4500);
        }catch(Exception failure){endHdr();}
    }
    private void receiveHdr(android.media.ImageReader source){
        byte[] data=null;
        try(android.media.Image image=source.acquireLatestImage()){
            if(image==null)return;
            java.nio.ByteBuffer buffer=image.getPlanes()[0].getBuffer();
            if(buffer.remaining()>0&&buffer.remaining()<=16*1024*1024){
                data=new byte[buffer.remaining()];buffer.get(data);
            }
        }catch(RuntimeException ignored){}
        ui.removeCallbacks(hdrLost);
        if(data==null){endHdr();return;}
        hdrShots.add(data);
        if(hdrShots.size()<hdrSteps.length)meterHdr();else endHdr();
    }
    /** Finishes with however many shots arrived: merge, keep the normal one, or keep the preview. */
    private void endHdr(){
        if(hdrShots==null)return;
        ui.removeCallbacks(hdrFire);ui.removeCallbacks(hdrLost);
        List<byte[]> shots=hdrShots;hdrShots=null;hdrArmed=false;
        if(shots.isEmpty()){finishStill(null);return;}
        boolean complete=shots.size()==hdrSteps.length;
        Bitmap preview=backup;backup=null;
        if(preview!=null)preview.recycle();
        final String input=wanted.key();
        final boolean pair=keepOriginal;
        final boolean low=stacking;
        final String name=low?"Low light":"HDR",suffix=low?"_LowLight":"_HDR";
        status.setText("Merging "+name+" · you can lower the phone");
        if(complete)try{
            previewRequest.set(CaptureRequest.CONTROL_AWB_LOCK,false);
            previewRequest.set(CaptureRequest.CONTROL_AE_LOCK,false);
            previewRequest.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,ev);
            session.setRepeatingRequest(previewRequest.build(),null,ui);
        }catch(Exception failure){closeCameraKeepingSave();}
        else closeCameraKeepingSave(); // A shot is still outstanding, so restart the camera.
        saver.execute(()->{
            byte[] merged=null;
            if(shots.size()>1)
                try{
                    byte[][] frames=shots.toArray(new byte[0][]);
                    merged=low?StackPhoto.render(getCacheDir(),frames):HdrPhoto.render(getCacheDir(),frames);
                }
                catch(java.io.IOException|RuntimeException|OutOfMemoryError ignored){ /* Keep the normal shot. */ }
            boolean normal=false,hdr=false;
            if(merged!=null)hdr=store(suffix,merged);
            if(!hdr||pair)normal=store("_Original",shots.get(0));
            final String message=hdr?(normal?name+" + original":name)+" saved in DCIM/Luma":
                normal?name+" couldn’t merge. Normal photo saved in DCIM/Luma":"Couldn’t save. Check available storage.";
            final boolean any=hdr||normal;
            ui.post(()->{
                saving=false;
                if(isDestroyed())return;
                if(any)results.put(input,"Photo saved");
                updatePin();status.setText(message);
            });
        });
    }
    private void closeCameraKeepingSave(){
        closeCamera();
        if(resumed)ui.postDelayed(this::open,320);
    }
    private boolean store(String suffix,byte[] data){
        Gallery file=new Gallery(getContentResolver(),suffix);
        try{return file.begin("image/jpeg",data.length)&&file.write(data)&&file.finish();}
        finally{file.abort();}
    }
    private void bestFrame(Bitmap best,long bestScore,int left,int token){
        if(!resumed||token!=generation||!ready){
            if(best!=null)best.recycle();saving=false;updatePin();return;
        }
        Bitmap frame=null;
        try{frame=texture.getBitmap();}catch(RuntimeException ignored){}
        final Bitmap shot=frame;
        saver.execute(()->{
            long score=-1;
            if(shot!=null){
                int w=shot.getWidth(),h=shot.getHeight();
                int[] pixels=new int[w*h];shot.getPixels(pixels,0,w,0,0,w,h);
                score=PhotoDetail.score(pixels,w,h);
            }
            boolean win=score>bestScore;
            Bitmap keep=win?shot:best,discard=win?best:shot;
            if(discard!=null)discard.recycle();
            final long high=Math.max(score,bestScore);
            ui.post(()->{
                if(isDestroyed()||token!=generation||!resumed){
                    if(keep!=null)keep.recycle();saving=false;updatePin();return;
                }
                if(left>1)ui.postDelayed(()->bestFrame(keep,high,left-1,token),85);
                else if(keep!=null)writePhoto(keep,null,true);
                else{saving=false;updatePin();status.setText("No frame available. Try again.");}
            });
        });
    }
    private void savePhoto(){
        if(!ready || saving)return;
        shotAngle=deviceAngle;
        if(full()&&jpegReader!=null){if(mode==HDR||mode==LOW)startHdr();else still();return;}
        if(mode==ENHANCE){
            saving=true;updatePin();status.setText("Choosing the sharpest frame…");
            bestFrame(null,-1,3,generation);return;
        }
        final Bitmap bitmap;
        try{bitmap=texture.getBitmap();}
        catch(RuntimeException e){status.setText("Preview unavailable. Please try again.");return;}
        if(bitmap==null)return;
        saving=true;updatePin();status.setText(photoRequest==null?"Saving photo…":"Preparing preview…");
        writePhoto(bitmap,null,false);
    }
    private static int brightness(Bitmap image){
        int total=0;
        for(int y=1;y<16;y+=2)for(int x=1;x<16;x+=2)
            total+=Color.green(image.getPixel(x*image.getWidth()/16,y*image.getHeight()/16));
        return total/64;
    }
    private static boolean usable(byte[] bytes,Bitmap preview,BitmapFactory.Options info){
        info.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,info);
        if(info.outWidth<=0||info.outHeight<=0||!"image/jpeg".equals(info.outMimeType))return false;
        BitmapFactory.Options small=new BitmapFactory.Options();
        small.inSampleSize=1;
        while(Math.max(info.outWidth,info.outHeight)/small.inSampleSize>256)small.inSampleSize*=2;
        Bitmap sample=BitmapFactory.decodeByteArray(bytes,0,bytes.length,small);
        if(sample==null)return false;
        try{return brightness(sample)>3||brightness(preview)<24;}
        finally{sample.recycle();}
    }
    private void writePhoto(Bitmap bitmap,byte[] original,boolean enhance){
        final String input=wanted.key();
        final boolean full=original!=null;
        final int style=mode>=3&&mode<HDR?mode-2:0;
        final boolean pair=keepOriginal;
        final int degrees=PhotoDetail.rotation(0,shotAngle,false);
        saver.execute(()->{
            boolean ok=false;
            boolean nativeSaved=false;
            String kind="Full JPEG";
            String dimensions=bitmap.getWidth()+" × "+bitmap.getHeight();
            Gallery output=new Gallery(getContentResolver());
            byte[] review=null;
            try{
                if(full){
                    BitmapFactory.Options bounds=new BitmapFactory.Options();
                    if(usable(original,bitmap,bounds)){
                        byte[] rendered=null;
                        if(style>0){
                            try{rendered=FullPhoto.render(getCacheDir(),original,style,bounds.outWidth,bounds.outHeight);}
                            catch(java.io.IOException|RuntimeException|OutOfMemoryError ignored){ /* Preserve original. */ }
                        }
                        boolean savedOriginal=false;
                        if(rendered==null||pair){
                            Gallery raw=new Gallery(getContentResolver(),"_Original");
                            try{savedOriginal=raw.begin("image/jpeg",original.length)&&raw.write(original)&&raw.finish();}
                            finally{raw.abort();}
                        }
                        if(rendered!=null){
                            Gallery edited=new Gallery(getContentResolver(),"_"+modes[style+2]);
                            try{nativeSaved=edited.begin("image/jpeg",rendered.length)&&edited.write(rendered)&&edited.finish();}
                            finally{edited.abort();}
                        }
                        if(rendered!=null&&!nativeSaved&&!savedOriginal)
                            savedOriginal=output.begin("image/jpeg",original.length)&&output.write(original)&&output.finish();
                        kind=nativeSaved?modes[style+2]+(savedOriginal?" + original":pair?" only":""):style>0?"Original only":"Full JPEG";
                        nativeSaved|=savedOriginal;
                        ok=nativeSaved;
                        if(ok)dimensions=bounds.outWidth+" × "+bounds.outHeight;
                    }
                }
                if(!ok){
                    output.abort();
                    if(enhance){
                        int w=bitmap.getWidth(),h=bitmap.getHeight();
                        int[] pixels=new int[w*h];bitmap.getPixels(pixels,0,w,0,0,w,h);
                        PhotoDetail.enhance(pixels,w,h);bitmap.setPixels(pixels,0,w,0,0,w,h);
                    }
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                    Bitmap oriented=bitmap;
                    if(degrees!=0&&photoRequest==null){
                        Matrix matrix=new Matrix();matrix.postRotate(degrees);
                        oriented=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),matrix,true);
                    }
                    dimensions=oriented.getWidth()+" × "+oriented.getHeight();
                    boolean encoded=oriented.compress(Bitmap.CompressFormat.JPEG,96,bytes);
                    if(oriented!=bitmap)oriented.recycle();
                    if(encoded){
                        byte[] data=bytes.toByteArray();
                        if(photoRequest!=null)review=data;
                        else ok=output.begin("image/jpeg",data.length)&&output.write(data)&&output.finish();
                    }
                }
            }catch(RuntimeException error){ok=false;
            }finally{bitmap.recycle();output.abort();}
            final byte[] jpeg=review;
            final boolean saved=ok;
            final String label=(nativeSaved?kind:enhance?"Enhanced preview":"Preview")+" · "+dimensions;
            ui.post(()->{
                saving=false;
                if(photoRequest!=null){
                    if(resumed&&!isDestroyed()){
                        updatePin();status.setText(jpeg==null?"Couldn’t take photo. Try again.":wanted.title());
                        if(jpeg!=null)photoRequest.review(this,saver,jpeg);
                    }
                    return;
                }
                if(!isDestroyed()){if(ready && saved)results.put(input,"Photo saved");updatePin();status.setText(saved?label+" saved in DCIM/Luma":"Couldn’t save. Check available storage.");}
            });
        });
    }
    private boolean entered;
    @Override protected void onResume(){
        super.onResume();resumed=true;if(tilt.canDetectOrientation())tilt.enable();
        if(!entered){readList(false);}
        else if(wanted!=null)ui.postDelayed(this::open,300);
    }
    @Override protected void onPause(){
        resumed=false;tilt.disable();inventory++;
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
            status.setText(summary());
            if(scanning)startQr();
            updatePin();
        }
    }
}
