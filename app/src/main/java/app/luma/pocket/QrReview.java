package app.luma.pocket;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.ByteArrayOutputStream;
import static app.luma.pocket.LumaViews.dp;
import static app.luma.pocket.LumaViews.rounded;

/** QR data only goes into plain TextViews. Nothing leaves the app until a button is tapped. */
final class QrReview {
    private static TextView text(Activity a,LinearLayout parent,String value,int size,int color,boolean bold){
        TextView label=new TextView(a);
        label.setTextColor(color);label.setTextSize(size);label.setText(value);
        label.setLineSpacing(dp(a,2),1f);
        if(bold)label.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(a,12);
        parent.addView(label,p);return label;
    }
    private static Button action(Activity a,LinearLayout parent,String label,boolean primary){
        Button b=LumaViews.button(a,label,primary);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(a,50));p.topMargin=dp(a,10);
        parent.addView(b,p);return b;
    }
    private static Intent wallet(Activity a){
        return a.getPackageManager().getLaunchIntentForPackage("com.google.android.apps.nbu.paisa.user");
    }
    private static void openWallet(Activity a,Dialog dialog){
        // Open only the app's launcher. The user imports the image within the wallet.
        try{
            Intent launch=wallet(a);
            if(launch==null)throw new ActivityNotFoundException();
            a.startActivity(launch);
            dialog.dismiss();
        }catch(ActivityNotFoundException|SecurityException failure){
            Toast.makeText(a,"QR saved. Open your payment app and choose the image.",Toast.LENGTH_LONG).show();
        }
    }
    // Save a verified, isolated copy of the symbol only when explicitly requested.
    private static void saveSymbol(Activity a,Dialog dialog,QrCode code,Button button,Button walletButton,boolean launch){
        button.setEnabled(false);button.setText("Checking QR…");
        if(walletButton!=null)walletButton.setEnabled(false);
        new Thread(()->{
            Gallery gallery=new Gallery(a.getContentResolver());
            boolean saved=false;
            Bitmap bitmap=null;
            try{
                int[] pixels=code.verifiedTile(960);
                bitmap=Bitmap.createBitmap(pixels,960,960,Bitmap.Config.ARGB_8888);
                ByteArrayOutputStream png=new ByteArrayOutputStream();
                if(bitmap.compress(Bitmap.CompressFormat.PNG,100,png)&&gallery.begin("image/png",png.size())
                    &&gallery.write(png.toByteArray()))saved=gallery.finish();
            }catch(RuntimeException ignored){}
            finally{
                if(bitmap!=null)bitmap.recycle();
                if(!saved)gallery.abort();
            }
            final boolean ok=saved;
            a.runOnUiThread(()->{
                if(a.isFinishing()||a.isDestroyed())return;
                button.setText(ok?"Saved in DCIM/Luma":"Try saving QR again");
                button.setEnabled(!ok);
                if(walletButton!=null){
                    walletButton.setEnabled(true);
                    if(ok){
                        walletButton.setText("Open Google Pay");
                        walletButton.setOnClickListener(v->openWallet(a,dialog));
                    }
                }
                if(!dialog.isShowing())return;
                if(ok&&launch&&dialog.getWindow().getDecorView().hasWindowFocus()){
                    openWallet(a,dialog);
                    return;
                }
                Toast.makeText(a,ok?"QR image saved to DCIM/Luma.":
                    "Couldn’t verify or save this image. Try scanning again.",Toast.LENGTH_LONG).show();
            });
        },"Luma-QR-export").start();
    }
    static Dialog show(Activity a,QrCode result,Runnable again){
        final boolean upi=result.kind==QrCode.Kind.UPI,web=result.kind==QrCode.Kind.WEB;
        final boolean merchant=result.kind==QrCode.Kind.MERCHANT,damaged=result.kind==QrCode.Kind.DAMAGED;
        final boolean unknownUpi=result.kind==QrCode.Kind.TEXT&&result.raw.trim().regionMatches(true,0,"upi:",0,4);
        final boolean opaque=result.kind==QrCode.Kind.TEXT&&result.raw.length()>80;
        final boolean importOption=upi||merchant||opaque||unknownUpi;
        Dialog d=new Dialog(a,android.R.style.Theme_Material_Dialog_NoActionBar);
        ScrollView scroll=new ScrollView(a);
        scroll.setBackground(rounded(a,LumaViews.SURFACE,24));
        LinearLayout panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(a,22);panel.setPadding(pad,pad,pad,pad);
        scroll.addView(panel,new ScrollView.LayoutParams(-1,-2));
        TextView badge=text(a,panel,"LUMA  ·  QR CODE",12,LumaViews.ACCENT,true);
        badge.setLetterSpacing(.1f);
        text(a,panel,upi?"UPI payment request":merchant?"Merchant QR":damaged?"Check this QR":unknownUpi?"Unrecognized UPI data":web?"Website":opaque?"Encoded QR data":"Text",24,Color.WHITE,true);
        if(web) text(a,panel,result.primary,18,0xffe4e5e8,true);
        String details=damaged?"Incomplete or unrecognized merchant data":(upi||merchant)?result.primary+(result.amount.isEmpty()?"":"\n₹"+result.amount):result.raw;
        final boolean hasId=!result.upiId.isEmpty();
        if(merchant&&hasId)details+="\n\nUPI ID\n"+result.upiId;
        ScrollView box=new ScrollView(a);
        TextView body=new TextView(a);
        body.setTextSize(16);body.setTextColor(Color.WHITE);body.setTextIsSelectable(true);
        body.setBackground(rounded(a,LumaViews.BACKGROUND,14));
        body.setText(details);body.setPadding(dp(a,15),dp(a,14),dp(a,15),dp(a,14));
        body.setTextDirection(View.TEXT_DIRECTION_LTR);
        if(opaque||unknownUpi){
            body.setMaxLines(2);
            body.setEllipsize(android.text.TextUtils.TruncateAt.END);
            body.setTextIsSelectable(false);
        }
        box.addView(body,new ScrollView.LayoutParams(-1,-2));
        LinearLayout.LayoutParams detailParams=new LinearLayout.LayoutParams(-1,-2);
        detailParams.bottomMargin=dp(a,12);panel.addView(box,detailParams);
        if(damaged)text(a,panel,"The field lengths or checksum could not be verified. Rescan the original code or ask the merchant for a new one.",14,0xffcbced6,false);
        if(unknownUpi||opaque)text(a,panel,"Luma could read the code but could not identify a standard payment request. Only use the image option for a trusted payment QR.",14,0xffcbced6,false);
        if(merchant)text(a,panel,"Merchant details come from the QR code. Confirm the recipient in your payment app.",14,0xffcbced6,false);
        if(importOption){
            text(a,panel,"In your payment app, open the QR scanner and select the newest image in DCIM/Luma. Verify the recipient and amount before paying.",15,Color.WHITE,false);
            text(a,panel,"No payment is started here. Check any earlier transaction before retrying. Saved codes may sync with your gallery.",13,0xffcbced6,false);
        }
        if(result.hasImage()&&!damaged){
            final Button pay=importOption&&wallet(a)!=null?action(a,panel,"Save QR & open Google Pay",true):null;
            final Button save=action(a,panel,pay==null?"Save QR image":"Save QR image only",importOption&&pay==null);
            if(pay!=null)pay.setOnClickListener(v->saveSymbol(a,d,result,save,pay,true));
            save.setOnClickListener(v->saveSymbol(a,d,result,save,pay,false));
        }
        if(opaque||unknownUpi){
            Button expand=action(a,panel,"Show full text",false);
            expand.setOnClickListener(v->{
                boolean open=body.getMaxLines()==2;
                body.setMaxLines(open?Integer.MAX_VALUE:2);
                body.setEllipsize(open?null:android.text.TextUtils.TruncateAt.END);
                expand.setText(open?"Hide full text":"Show full text");
            });
        }
        if(web){
            text(a,panel,"Check the address before opening this link.",14,0xffcbced6,false);
            action(a,panel,"Open link",true).setOnClickListener(v->{
                try {
                    Uri link=Uri.parse(result.raw).normalizeScheme();
                    if(!"https".equals(link.getScheme())&&!"http".equals(link.getScheme()))return;
                    a.startActivity(new Intent(Intent.ACTION_VIEW,link).addCategory(Intent.CATEGORY_BROWSABLE));
                    d.dismiss();
                }catch(ActivityNotFoundException|SecurityException e){
                    Toast.makeText(a,"No app could open this link. You can copy it instead.",Toast.LENGTH_LONG).show();
                }
            });
        }
        if(!damaged&&(!merchant||hasId)&&!unknownUpi){
            final Button copy=action(a,panel,hasId?"Copy UPI ID":web?"Copy link":"Copy text",!web&&!hasId&&!opaque);
            copy.setOnClickListener(v->{
                ClipboardManager clipboard=a.getSystemService(ClipboardManager.class);
                ClipData item=ClipData.newPlainText("QR code",hasId?result.upiId:result.raw);
                if(Build.VERSION.SDK_INT>=33){
                    PersistableBundle extras=new PersistableBundle();
                    extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true);item.getDescription().setExtras(extras);
                }
                if(clipboard!=null){clipboard.setPrimaryClip(item);copy.setText("Copied");}
            });
        }
        action(a,panel,again==null?"Done":"Scan again",false).setOnClickListener(v->{
            d.dismiss();if(again!=null)again.run();
        });
        d.setContentView(scroll);d.setCanceledOnTouchOutside(true);
        Window window=d.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.CENTER);
        window.setDimAmount(.68f);
        d.show();
        int width=Math.min(dp(a,430),a.getResources().getDisplayMetrics().widthPixels-dp(a,32));
        window.setLayout(width,WindowManager.LayoutParams.WRAP_CONTENT);
        return d;
    }
}
