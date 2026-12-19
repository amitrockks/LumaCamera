package app.luma.pocket;

import android.Manifest;
import android.app.*;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.hardware.camera2.CameraManager;
import org.json.JSONObject;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int VIDEO = 31, AUDIO = 32, DIRECT = 33, PICK_QR = 34;
    // Used as a secure WebView origin for our in-memory document. Never fetched.
    private static final String ORIGIN = "https://appassets.androidplatform.net/";
    private WebView web;
    private final ExecutorService inventory=Executors.newSingleThreadExecutor();
    private Gallery gallery;
    private PhotoBridge photos;
    private PhotoRequest request;
    private final QrReader qr=new QrReader();
    private Dialog qrReview;
    private boolean scanOnEntry;
    private Uri pendingImage;
    private PermissionRequest audioRequest;
    private boolean askingCamera;
    private volatile boolean foreground;
    private final Soundtrack sound=new Soundtrack();
    private static final int REPORT=35;
    private String pendingReport;
    private int micToken;
    private String route=CameraPlan.REAR_SCAN, pinned="";

    static void fitWindow(Activity activity, View root) {
        activity.getWindow().setStatusBarColor(0xff090a0c);
        activity.getWindow().setNavigationBarColor(0xff090a0c);
        if (Build.VERSION.SDK_INT>=35) {
            root.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(safe.left,safe.top,safe.right,safe.bottom);
                return WindowInsets.CONSUMED;
            });
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String action=getIntent().getAction();
        if(Intent.ACTION_GET_CONTENT.equals(action)||android.provider.MediaStore.ACTION_IMAGE_CAPTURE.equals(action)){
            setResult(RESULT_CANCELED);
            try{request=PhotoRequest.read(this);}
            catch(RuntimeException invalid){
                Toast.makeText(this,"Can’t accept this photo request. Open Luma and use Share.",Toast.LENGTH_LONG).show();
                finish();return;
            }
        }
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(0xff090a0c);
        fitWindow(this,frame);
        setContentView(frame);
        gallery = new Gallery(getContentResolver());
        try {
            web = new WebView(this);
            web.setBackgroundColor(0xff090a0c);
            frame.addView(web, new FrameLayout.LayoutParams(-1,-1));
            WebSettings s = web.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setAllowFileAccess(false);
            s.setAllowContentAccess(false);
            s.setBlockNetworkLoads(true);
            s.setMediaPlaybackRequiresUserGesture(false);
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            web.setWebViewClient(new WebViewClient(){
                @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
                    return true;
                }
            });
            web.setWebChromeClient(new WebChromeClient(){
                @Override public void onPermissionRequest(PermissionRequest req) {
                    Uri origin=req.getOrigin();
                    String[] resources=req.getResources();
                    if (!foreground || origin==null || !"https".equals(origin.getScheme())
                        || !"appassets.androidplatform.net".equals(origin.getHost())
                        || resources.length!=1) { req.deny(); return; }
                    String type=resources[0];
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(type) && allowed(Manifest.permission.CAMERA)) {
                        req.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                    } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(type)) {
                        if (allowed(Manifest.permission.RECORD_AUDIO)) {
                            req.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                        } else if(audioRequest==null) {
                            audioRequest=req;
                            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},AUDIO);
                        } else req.deny();
                    } else req.deny();
                }
                @Override public void onPermissionRequestCanceled(PermissionRequest request) {
                    if (audioRequest==request) audioRequest=null;
                }
            });
            if(request==null){
                web.addJavascriptInterface(gallery,"LumaGallery");
                photos=new PhotoBridge(getCacheDir());
                web.addJavascriptInterface(photos,"LumaPhotos");
                web.addJavascriptInterface(new Audio(),"LumaAudio");
            }
            else web.addJavascriptInterface(new CaptureBridge(bytes->runOnUiThread(()->{
                if(foreground && web!=null)request.review(this,inventory,bytes);
            })),"LumaCapture");
            web.addJavascriptInterface(new Phone(),"LumaPhone");
            web.loadDataWithBaseURL(ORIGIN,localPage(),"text/html",null,ORIGIN);
        } catch(Exception failure) {
            frame.removeAllViews();
            Button btn=LumaViews.button(this,"Open Android photo mode",true);
            btn.setOnClickListener(v -> direct());
            frame.addView(btn,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        }
    }

    private String text(String name) throws IOException {
        try(InputStream in=getAssets().open(name)) {
            return new String(read(in),StandardCharsets.UTF_8);
        }
    }
    private byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        byte[] chunk=new byte[16384];
        int n;
        while((n=in.read(chunk))!=-1)buf.write(chunk,0,n);
        return buf.toByteArray();
    }
    private String data(String name,String mime) throws IOException {
        try(InputStream in=getAssets().open(name)) {
            return "data:"+mime+";base64,"+Base64.encodeToString(read(in),Base64.NO_WRAP);
        }
    }
    private String localPage() throws IOException {
        String css=text("style.css")
            .replace("400Regular.woff",data("400Regular.woff","font/woff"))
            .replace("700Bold.woff",data("700Bold.woff","font/woff"))
            .replace("dusk-portrait.webp",data("dusk-portrait.webp","image/webp"))
            .replace("dusk.webp",data("dusk.webp","image/webp"));
        return text("index.html").replace("./aperture.svg",data("aperture.svg","image/svg+xml"))
            .replace("<!--STYLE-->","<style>"+css+"</style>")
            .replace("<!--CODE-->","<script>"+text("media.js")+"\n"+text("movie.js")+"\n"+text("app.js")+"\n"+text("health.js")+"</script>");
    }

    private boolean allowed(String p){return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    public final class Audio {
        @JavascriptInterface public void request(int token){
            runOnUiThread(()->{
                if(web==null||!foreground||token<=0)return;
                if(allowed(Manifest.permission.RECORD_AUDIO))answerMic(token,true);
                else if(micToken!=0||audioRequest!=null)answerMic(token,false);
                else{
                    micToken=token;
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},AUDIO);
                }
            });
        }
        @JavascriptInterface public boolean start(){
            synchronized(sound){
                return foreground&&allowed(Manifest.permission.RECORD_AUDIO)&&sound.start(getCacheDir());
            }
        }
        @JavascriptInterface public int stop(){return sound.rewind();}
        @JavascriptInterface public String read(){return sound.read();}
        @JavascriptInterface public void clear(){sound.clear();}
        @JavascriptInterface public void settings(){
            runOnUiThread(()->{
                if(!foreground)return;
                try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package",getPackageName(),null)));}
                catch(ActivityNotFoundException ignored){}
            });
        }
    }
    private void answerMic(int token,boolean granted){
        if(web!=null)web.evaluateJavascript("window.micResult("+token+","+granted+")",null);
    }
    public final class Phone {
        @JavascriptInterface public void cancelCapture(){
            runOnUiThread(()->{if(request!=null&&!request.writing())finish();});
        }
        @JavascriptInterface public void share(String key){
            runOnUiThread(()->{
                if(!foreground||request!=null||web==null)return;
                Uri uri=gallery.resolve(key);
                if(uri==null)return;
                try{
                    String mime=getContentResolver().getType(uri);
                    if(mime==null)throw new ActivityNotFoundException();
                    Intent send=new Intent(Intent.ACTION_SEND).setType(mime)
                        .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    send.setClipData(android.content.ClipData.newRawUri("Luma capture",uri));
                    startActivity(Intent.createChooser(send,"Share capture"));
                }catch(RuntimeException e){
                    Toast.makeText(MainActivity.this,"Can’t share this capture. Check your gallery.",Toast.LENGTH_LONG).show();
                }
            });
        }
        @JavascriptInterface public void requestCamera() {
            runOnUiThread(()->{
                if(!foreground||web==null||askingCamera)return;
                if(allowed(Manifest.permission.CAMERA)) answerCamera();
                else {
                    askingCamera=true;
                    requestPermissions(new String[]{Manifest.permission.CAMERA}, VIDEO);
                }
            });
        }
        @JavascriptInterface public String deviceSummary(){
            return Build.MANUFACTURER+" "+Build.MODEL+" · Android "+Build.VERSION.RELEASE;
        }
        @JavascriptInterface public void exportReport(String text){
            if(text==null||text.length()>65536)return;
            runOnUiThread(()->{
                if(!foreground||request!=null||pendingReport!=null)return;
                pendingReport=text;
                try{
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
                        .putExtra(Intent.EXTRA_TITLE,"Luma-Camera-Health.txt"),REPORT);
                }catch(ActivityNotFoundException e){
                    pendingReport=null;
                    Toast.makeText(MainActivity.this,"No file picker available",Toast.LENGTH_LONG).show();
                }
            });
        }
        @JavascriptInterface public void listCameras(int token) {
            // Release the synchronous JS bridge while Android queries camera metadata.
            runOnUiThread(()->{
                if(!foreground || web==null)return;
                inventory.execute(()->{
                    String list=allowed(Manifest.permission.CAMERA)
                        ?CameraInputs.json(getSystemService(CameraManager.class)).toString():"[]";
                    runOnUiThread(()->{
                        if(web!=null && foreground)
                            web.evaluateJavascript("window.androidInputs("+token+","+list+")",null);
                    });
                });
            });
        }
        @JavascriptInterface public void scanFrame(int token,String jpeg) {
            runOnUiThread(()->{
                if(!foreground||web==null||!allowed(Manifest.permission.CAMERA))return;
                qr.jpeg(jpeg,code->{
                    if(!foreground||web==null)return;
                    // Only send a token and success flag into the page. Scanned text is never code.
                    web.evaluateJavascript("window.qrFrameRead("+token+","+(code!=null)+")",accepted->{
                        if(code==null||!"true".equals(accepted)||web==null||!foreground||
                           isFinishing()||isDestroyed()||(qrReview!=null&&qrReview.isShowing()))return;
                        displayResult(code,true);
                    });
                });
            });
        }
        @JavascriptInterface public void pickQrImage(){
            runOnUiThread(()->{
                if(!foreground||web==null)return;
                Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT);
                picker.setType("image/*");
                picker.addCategory(Intent.CATEGORY_OPENABLE);
                try{startActivityForResult(picker,PICK_QR);}
                catch(ActivityNotFoundException e){Toast.makeText(MainActivity.this,"No image picker available.",Toast.LENGTH_LONG).show();}
            });
        }
        @JavascriptInterface public void openPhoto(String requested, String remembered,boolean scan) {
            runOnUiThread(()->{
                if(foreground && requested!=null){
                    scanOnEntry=scan; route=requested; pinned=remembered==null?"":remembered; direct();
                }
            });
        }
    }
    private void direct(){
        if(allowed(Manifest.permission.CAMERA)){
            Intent intent=new Intent(this,DirectCamera.class);
            intent.putExtra("scan",scanOnEntry).putExtra("route",route).putExtra("pinned",pinned);
            if(request!=null)request.attach(intent);
            startActivityForResult(intent,DIRECT);
        }else requestPermissions(new String[]{Manifest.permission.CAMERA},DIRECT);
    }
    @Override protected void onActivityResult(int code,int result,Intent data) {
        super.onActivityResult(code,result,data);
        if(code==REPORT){
            String report=pendingReport;pendingReport=null;
            Uri uri=data==null?null:data.getData();
            if(result==RESULT_OK&&report!=null&&uri!=null&&"content".equals(uri.getScheme())){
                inventory.execute(()->{
                    boolean written=false;
                    try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                        if(out==null)throw new IOException();
                        out.write(report.getBytes(StandardCharsets.UTF_8));
                        written=true;
                    }catch(IOException|RuntimeException failure){written=false;}
                    String message=written?"Report saved":"Couldn’t save report";
                    runOnUiThread(()->Toast.makeText(MainActivity.this,message,Toast.LENGTH_SHORT).show());
                });
            }
            return;
        }
        if(code==DIRECT && request!=null){
            if(result==RESULT_OK){setResult(RESULT_OK,data);finish();}
            return;
        }
        if(code==PICK_QR && result==RESULT_OK && data!=null)pendingImage=data.getData();
        if(code==DIRECT && result==RESULT_OK && data!=null && web!=null) {
            web.evaluateJavascript("window.androidPreference("+JSONObject.quote(data.getStringExtra("id"))+
                ","+JSONObject.quote(data.getStringExtra("label"))+")",null);
        }
    }
    private void displayResult(QrCode code,boolean live){
        qrReview=QrReview.show(this,code,live?()->{
            if(web!=null && foreground)web.evaluateJavascript("window.qrResume()",null);
        }:null);
        qrReview.setOnDismissListener(d->{if(qrReview==d)qrReview=null;});
    }
    @Override protected void onPostResume(){
        super.onPostResume();
        if(pendingImage!=null){
            Uri selected=pendingImage;pendingImage=null;
            Toast.makeText(this,"Scanning photo…",Toast.LENGTH_SHORT).show();
            qr.image(getContentResolver(),selected,-1,-1,photo->{
                if(!foreground||web==null||isFinishing()||isDestroyed())return;
                if(photo.code!=null)displayResult(photo.code,false);
                else if(photo.preview!=null)retryPhoto(selected,photo);
                else Toast.makeText(this,photo.opened?"Couldn’t prepare the preview. Try a cropped copy.":
                    "Couldn’t open this photo. Choose a local JPEG or PNG.",Toast.LENGTH_LONG).show();
            });
        }
    }

    private void retryPhoto(Uri uri,QrReader.Photo photo){
        ImageView image=new ImageView(this);
        image.setImageBitmap(photo.preview);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setContentDescription("Tap the center of the QR code to scan that area");
        AlertDialog dialog=new AlertDialog.Builder(this)
            .setTitle("Tap the center of the QR code")
            .setMessage("No code found in the full photo ("+photo.width+" × "+photo.height+"). Tap to scan a smaller area.")
            .setView(image).setNegativeButton("Close",null).create();
        qrReview=dialog;
        dialog.setOnDismissListener(d->{
            image.setImageDrawable(null);
            if(qrReview==dialog){qr.cancel();qrReview=null;}
        });
        image.setOnTouchListener((v,event)->{
            if(event.getActionMasked()!=MotionEvent.ACTION_UP || !image.isEnabled())return true;
            android.graphics.Matrix inverse=new android.graphics.Matrix();
            if(!image.getImageMatrix().invert(inverse))return true;
            float[] point={event.getX(),event.getY()};
            inverse.mapPoints(point);
            float x=point[0]/image.getDrawable().getIntrinsicWidth();
            float y=point[1]/image.getDrawable().getIntrinsicHeight();
            if(x<0||x>1||y<0||y>1)return true;
            image.setEnabled(false);
            dialog.setMessage("Scanning the selected area…");
            qr.image(getContentResolver(),uri,x,y,area->{
                if(!foreground||!dialog.isShowing()||isFinishing()||isDestroyed())return;
                if(area.code!=null){dialog.dismiss();displayResult(area.code,false);return;}
                image.setEnabled(true);
                dialog.setMessage(area.opened?"Still unreadable. Tap again or try a closer, sharper photo.":
                    "Couldn’t reopen this photo. Choose a local copy.");
            });
            return true;
        });
        dialog.show();
    }
    private void answerCamera(){
        askingCamera=false;
        if(web!=null)web.evaluateJavascript("window.phoneResult("+allowed(Manifest.permission.CAMERA)+")",null);
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants) {
        super.onRequestPermissionsResult(code,permissions,grants);
        if (code==VIDEO) answerCamera();
        if (code==DIRECT) {
            if(allowed(Manifest.permission.CAMERA))direct();
            else Toast.makeText(this,"Allow Camera in Android settings for Luma Camera.",Toast.LENGTH_LONG).show();
        }
        if(code==AUDIO && micToken!=0){
            int token=micToken;micToken=0;
            answerMic(token,allowed(Manifest.permission.RECORD_AUDIO));
        }
        if(code==AUDIO && audioRequest!=null){
            PermissionRequest req=audioRequest;audioRequest=null;
            if(allowed(Manifest.permission.RECORD_AUDIO)&&foreground)
                req.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
            else req.deny();
        }
    }
    @Override protected void onStart(){super.onStart();foreground=true;if(web!=null)web.onResume();}
    @Override protected void onStop(){
        foreground=false;
        sound.stop();
        qr.cancel();
        if(qrReview!=null)qrReview.dismiss();
        if(web!=null) {
            web.evaluateJavascript("if(typeof turnOff==='function') turnOff()",null);
            web.onPause();
        }
        super.onStop();
    }
    @Override public void onBackPressed() {
        if(request!=null&&request.writing())return;
        if(web==null) {finish();return;}
        web.evaluateJavascript("window.handlePhoneBack ? window.handlePhoneBack() : 'leave'",answer->{
            if ("\"unsaved\"".equals(answer)) {
                new AlertDialog.Builder(this).setTitle("Leave Luma?")
                    .setMessage("Unsaved captures will be lost. Open the gallery to save them first.")
                    .setNegativeButton("Stay",null).setPositiveButton("Leave",(d,w)->finish()).show();
            } else if (!"\"handled\"".equals(answer)) finish();
        });
    }
    @Override protected void onDestroy(){
        if(web!=null) {
            web.removeJavascriptInterface("LumaGallery");
            web.removeJavascriptInterface("LumaPhotos");
            web.removeJavascriptInterface("LumaAudio");
            web.removeJavascriptInterface("LumaCapture");
            web.removeJavascriptInterface("LumaPhone");
            web.destroy(); web=null;
        }
        sound.clear();
        if(request!=null)request.close();
        qr.close();
        inventory.shutdownNow();
        if(gallery!=null)gallery.abort();
        if(photos!=null)photos.close();
        super.onDestroy();
    }
}
