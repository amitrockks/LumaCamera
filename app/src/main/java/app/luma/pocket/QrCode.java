package app.luma.pocket;

import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.net.URI;
import java.net.URLDecoder;
import java.util.*;

/** Offline QR-only decoder. No Android dependencies, so the same code runs in JVM tests. */
final class QrCode {
    enum Kind { TEXT, WEB, UPI }
    final String raw, primary, amount;
    final Kind kind;

    private QrCode(String raw, Kind kind, String primary, String amount) {
        this.raw=raw;this.kind=kind;this.primary=primary;this.amount=amount;
    }

    static QrCode read(int[] rgb,int w,int h) {
        if(w<21 || h<21 || w>2048 || h>2048 || rgb==null || w*h!=rgb.length)return null;
        LuminanceSource input=new RGBLuminanceSource(w,h,rgb);
        Map<DecodeHintType,Object> options=new EnumMap<>(DecodeHintType.class);
        options.put(DecodeHintType.TRY_HARDER,Boolean.TRUE);
        for(int pass=0;pass<2;pass++){
            try {
                BinaryBitmap image=new BinaryBitmap(new HybridBinarizer(pass==0?input:input.invert()));
                String text=new QRCodeReader().decode(image,options).getText();
                if(text!=null && !text.isEmpty())return parse(text);
            }catch(ReaderException | RuntimeException unreadable){ /* Wait for a clearer view. */ }
        }
        return null;
    }

    // All unrecognized content is inert text. Never pass a scanned Android intent to the OS.
    static QrCode parse(String raw){
        QrCode text=new QrCode(raw,Kind.TEXT,raw,"");
        if(raw.length()>4096 || raw.indexOf('\\')>=0)return text;
        for(int i=0;i<raw.length();i++) {
            char c=raw.charAt(i);
            if(Character.isISOControl(c)||Character.getType(c)==Character.FORMAT)return text;
        }
        try{
            URI uri=new URI(raw);
            String scheme=uri.getScheme(),host=uri.getHost();
            if(host==null || uri.getRawUserInfo()!=null || uri.getPort()>65535)return text;
            if("https".equalsIgnoreCase(scheme)||"http".equalsIgnoreCase(scheme))
                return new QrCode(raw,Kind.WEB,host,"");
            if(!"upi".equalsIgnoreCase(scheme)||!"pay".equalsIgnoreCase(uri.getRawAuthority())||
                !uri.getRawPath().isEmpty() || uri.getRawFragment()!=null || uri.getRawQuery()==null)return text;
            Map<String,String> params=new HashMap<>();
            for(String part:uri.getRawQuery().split("&")){
                String[] pair=part.split("=",2);
                if(pair.length!=2||!pair[0].matches("[A-Za-z0-9_.-]+"))return text;
                String key=pair[0].toLowerCase(Locale.ROOT);
                String value=URLDecoder.decode(pair[1],"UTF-8");
                if(params.put(key,value)!=null || value.indexOf('\n')>=0 || value.indexOf('\r')>=0)return text;
            }
            String vpa=params.get("pa"), amount=params.getOrDefault("am","");
            if(vpa==null || !vpa.matches("[A-Za-z0-9._+-]{1,128}@[A-Za-z0-9.-]{1,64}"))return text;
            if(!amount.isEmpty() && !amount.matches("[0-9]{1,12}(\\.[0-9]{1,2})?"))return text;
            if(!"INR".equalsIgnoreCase(params.getOrDefault("cu","INR")))return text;
            return new QrCode(raw,Kind.UPI,vpa,amount);
        }catch(Exception invalid){return text;}
    }
}
