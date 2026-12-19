package app.luma.requesttest;

import android.app.Activity;
import android.os.Bundle;
import android.content.*;
import android.graphics.*;
import android.provider.MediaStore;
import android.widget.*;
import android.view.*;

public final class TestActivity extends Activity {
    private ImageView result;
    private TextView message;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18),dp(44),dp(18),dp(32));
        box.setBackgroundColor(0xff101116);
        TextView title=new TextView(this);
        title.setText("Luma Request Test");title.setTextColor(0xffffda47);title.setTextSize(24);
        box.addView(title);
        message=new TextView(this);message.setTextSize(16);
        message.setText("Start with Request photo. Only the gallery test keeps a copy in DCIM/Luma.");
        message.setPadding(0,dp(12),0,dp(12));box.addView(message);
        result=new ImageView(this);
        box.addView(result,new LinearLayout.LayoutParams(-1,0,1));
        String[] labels={"Request photo","Request thumbnail","Request gallery copy"};
        for(int i=0;i<labels.length;i++){
            final int code=i+1;
            Button action=new Button(this);action.setText(labels[i]);action.setAllCaps(false);
            action.setOnClickListener(v->launch(code));box.addView(action,-1,dp(54));
        }
        setContentView(box);
    }
    private void launch(int code){
        result.setImageDrawable(null);Output.file(this).delete();
        message.setText("Waiting for Luma…");
        Intent i=new Intent(code==3?Intent.ACTION_GET_CONTENT:MediaStore.ACTION_IMAGE_CAPTURE)
            .setPackage("app.luma.pocket.beta");
        if(code==3)i.setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        if(code==1){
            i.putExtra(MediaStore.EXTRA_OUTPUT,Output.URI);
            i.setClipData(ClipData.newRawUri("Photo",Output.URI));
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        }
        try{startActivityForResult(i,code);}
        catch(RuntimeException e){message.setText("Couldn’t launch Luma. Check that Luma Camera 1.7.0 is installed.");}
    }
    @Override protected void onActivityResult(int code,int status,Intent data){
        super.onActivityResult(code,status,data);
        try{
            if(status!=RESULT_OK){
                message.setText(Output.file(this).length()>0?"Unexpected output after cancellation.":"Cancelled. No photo returned.");return;
            }
            Bitmap image;
            if(code==2)image=data.getParcelableExtra("data");
            else{
                ImageDecoder.Source source=code==1?ImageDecoder.createSource(Output.file(this)):
                    ImageDecoder.createSource(getContentResolver(),data.getData());
                image=ImageDecoder.decodeBitmap(source,(d,info,s)->{
                    int edge=Math.max(info.getSize().getWidth(),info.getSize().getHeight());
                    d.setTargetSampleSize(Math.max(1,(edge+1399)/1400));
                });
            }
            if(image==null)throw new IllegalArgumentException();
            result.setImageBitmap(image);
            message.setText(code==1?"Photo received. Temporary file removed.":code==2?"Thumbnail received.":"Gallery copy opened successfully.");
        }catch(Exception e){message.setText("The photo couldn’t be opened.");}
        finally{Output.file(this).delete();}
    }
}
