package app.luma.pocket;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.widget.Button;

/** Shared styling for screens that run outside WebView. */
final class LumaViews {
    private LumaViews() {}
    static final int BACKGROUND=0xff090a0c, SURFACE=0xff15171c, ACCENT=0xffffda47;

    static int dp(Activity a,int n) {
        return Math.round(n*a.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable rounded(Activity a,int color,int radius) {
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(a,radius));
        return bg;
    }

    static Button button(Activity a,String label,boolean primary) {
        Button b=new Button(a);
        b.setText(label);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMaxLines(1);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinimumHeight(dp(a,48));
        b.setLetterSpacing(0f);
        b.setAutoSizeTextTypeUniformWithConfiguration(12,16,1,TypedValue.COMPLEX_UNIT_SP);
        b.setTextColor(primary?BACKGROUND:Color.WHITE);
        GradientDrawable bg=rounded(a,primary?ACCENT:0xff21242b,28);
        if(!primary)bg.setStroke(dp(a,1),0x1bffffff);
        ColorStateList ripple=ColorStateList.valueOf(primary?0x28000000:0x33ffffff);
        b.setBackground(new RippleDrawable(ripple,bg,null));
        b.setPadding(dp(a,8),0,dp(a,8),0);
        return b;
    }
}
