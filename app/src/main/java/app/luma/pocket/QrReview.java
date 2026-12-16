package app.luma.pocket;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;

/** QR data only goes into plain TextViews. Nothing leaves the app until a button is tapped. */
final class QrReview {
    private static int dp(Activity a,int n){
        return Math.round(n*a.getResources().getDisplayMetrics().density);
    }
    private static GradientDrawable rounded(Activity a,int color,int radius) {
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(a,radius));return bg;
    }
    private static TextView text(Activity a,LinearLayout parent,String value,int size,int color,boolean bold){
        TextView label=new TextView(a);
        label.setTextColor(color);label.setTextSize(size);label.setText(value);
        label.setLineSpacing(dp(a,2),1f);
        if(bold)label.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(a,12);
        parent.addView(label,p);return label;
    }
    private static Button action(Activity a,LinearLayout parent,String label,boolean primary){
        Button b=new Button(a);b.setText(label);b.setAllCaps(false);b.setTextSize(16);
        b.setTextColor(primary?0xff101114:Color.WHITE);b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(rounded(a,primary?0xffffda47:0xff33353c,30));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(a,50));p.topMargin=dp(a,10);
        parent.addView(b,p);return b;
    }
    static Dialog show(Activity a,QrCode result,Runnable again){
        final boolean upi=result.kind==QrCode.Kind.UPI,web=result.kind==QrCode.Kind.WEB;
        Dialog d=new Dialog(a,android.R.style.Theme_Material_Dialog_NoActionBar);
        ScrollView scroll=new ScrollView(a);
        scroll.setBackground(rounded(a,0xff1b1c20,24));
        LinearLayout panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(a,22);panel.setPadding(pad,pad,pad,pad);
        scroll.addView(panel,new ScrollView.LayoutParams(-1,-2));
        TextView badge=text(a,panel,"LUMA    /    QR CODE",12,0xffffda47,true);
        badge.setLetterSpacing(.1f);
        text(a,panel,upi?"UPI payment request":web?"Website":"Text",24,Color.WHITE,true);
        if(web) text(a,panel,result.primary,18,0xffe4e5e8,true);
        String details=upi?result.primary+(result.amount.isEmpty()?"":"\n₹"+result.amount):result.raw;
        ScrollView box=new ScrollView(a);
        TextView body=new TextView(a);
        body.setTextSize(16);body.setTextColor(Color.WHITE);body.setTextIsSelectable(true);
        body.setBackground(rounded(a,0xff101114,14));
        body.setText(details);body.setPadding(dp(a,15),dp(a,14),dp(a,15),dp(a,14));
        body.setTextDirection(View.TEXT_DIRECTION_LTR);
        box.addView(body,new ScrollView.LayoutParams(-1,-2));
        LinearLayout.LayoutParams detailParams=new LinearLayout.LayoutParams(-1,-2);
        detailParams.bottomMargin=dp(a,12);panel.addView(box,detailParams);
        if(upi)text(a,panel,"Check the recipient and amount in your payment app before approving. Luma never asks for your PIN.",14,0xffcbced6,false);
        if(web)text(a,panel,"Check the address before opening this link.",14,0xffcbced6,false);
        if(upi||web){
            action(a,panel,upi?"Open UPI app":"Open link",true).setOnClickListener(v->{
                try {
                    Intent view=new Intent(Intent.ACTION_VIEW,Uri.parse(result.raw).normalizeScheme());
                    if(web)view.addCategory(Intent.CATEGORY_BROWSABLE);
                    a.startActivity(upi?Intent.createChooser(view,"Choose your UPI app"):view);
                    d.dismiss();
                }catch(RuntimeException e){
                    Toast.makeText(a,upi?"No compatible UPI app found. You can copy the UPI ID.":"No app could open this link. You can copy it instead.",Toast.LENGTH_LONG).show();
                }
            });
        }
        final Button copy=action(a,panel,upi?"Copy UPI ID":web?"Copy link":"Copy text",!web&&!upi);
        copy.setOnClickListener(v->{
            ClipboardManager clipboard=a.getSystemService(ClipboardManager.class);
            ClipData item=ClipData.newPlainText("QR code",upi?result.primary:result.raw);
            if(Build.VERSION.SDK_INT>=33){
                PersistableBundle extras=new PersistableBundle();
                extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE,true);item.getDescription().setExtras(extras);
            }
            if(clipboard!=null){clipboard.setPrimaryClip(item);copy.setText("Copied");}
        });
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
