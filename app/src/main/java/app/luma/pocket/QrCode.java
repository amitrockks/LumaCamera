package app.luma.pocket;

import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.qrcode.decoder.Decoder;
import com.google.zxing.qrcode.detector.Detector;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.net.URLDecoder;
import java.util.*;

/** Offline QR-only decoder. No Android dependencies, so the same code runs in JVM tests. */
final class QrCode {
    enum Kind { TEXT, WEB, UPI, MERCHANT, DAMAGED }
    private BitMatrix modules;
    boolean hasImage(){return modules!=null;}

    // Preserve sampled modules rather than re-encoding signed or binary payloads.
    // A white four-module margin helps other scanners locate the code.
    int[] tile(int size){
        if(modules==null||size<modules.getWidth()+8||size>1200)throw new IllegalArgumentException();
        int n=modules.getWidth(),scale=size/(n+8),pad=(size-scale*n)/2;
        int[] rgb=new int[size*size];
        Arrays.fill(rgb,0xffffffff);
        for(int y=0;y<n;y++)for(int x=0;x<n;x++)if(modules.get(x,y)){
            int start=(pad+y*scale)*size+pad+x*scale;
            for(int k=0;k<scale;k++,start+=size)Arrays.fill(rgb,start,start+scale,0xff000000);
        }
        return rgb;
    }
    int[] verifiedTile(int size){
        int[] pixels=tile(size);
        if(matches(pixels,size))return pixels;
        // Only a checksum-valid, printable ASCII merchant envelope can be
        // reconstructed without ambiguity about character encoding.
        if(kind==Kind.MERCHANT && raw.matches("[ -~]+")){
            try{
                BitMatrix clean=new com.google.zxing.qrcode.QRCodeWriter().encode(
                    raw,BarcodeFormat.QR_CODE,size,size);
                if(clean.getWidth()==size && clean.getHeight()==size){
                    for(int y=0;y<size;y++)for(int x=0;x<size;x++)
                        pixels[y*size+x]=clean.get(x,y)?0xff000000:0xffffffff;
                    if(matches(pixels,size))return pixels;
                }
            }catch(WriterException ignored){}
        }
        throw new IllegalStateException("QR did not round-trip");
    }
    private boolean matches(int[] pixels,int size){
        QrCode check=read(pixels,size,size);
        return check!=null && check.kind==kind && check.raw.equals(raw);
    }
    final String raw, primary, amount, upiId;
    final Kind kind;

    private QrCode(String raw, Kind kind, String primary, String amount) {
        this(raw,kind,primary,amount,kind==Kind.UPI?primary:"");
    }
    private QrCode(String raw,Kind kind,String primary,String amount,String upiId){
        this.upiId=upiId;
        this.raw=raw;this.kind=kind;this.primary=primary;this.amount=amount;
    }

    static QrCode read(int[] rgb,int w,int h) {
        if(w<21 || h<21 || w>2048 || h>2048 || rgb==null || w*h!=rgb.length)return null;
        LuminanceSource input=new RGBLuminanceSource(w,h,rgb);
        Map<DecodeHintType,Object> options=new EnumMap<>(DecodeHintType.class);
        options.put(DecodeHintType.TRY_HARDER,Boolean.TRUE);
        int[] enlarged=null;
        for(int pass=0;pass<17;pass++){
            try {
                BitMatrix pixels;
                if(pass<4){
                    LuminanceSource src=(pass&1)==0?input:input.invert();
                    BinaryBitmap image=new BinaryBitmap(pass<2?new HybridBinarizer(src):new GlobalHistogramBinarizer(src));
                    pixels=image.getBlackMatrix();
                }else if(pass<7){
                    pixels=localMask(rgb,w,h,pass==6?8:5,pass==5?-2:2);
                }else if(pass<9){
                    // A colored surround can skew global contrast while glare breaks
                    // finder rings locally. Try two nearby cutoffs on green alone.
                    pixels=greenMask(rgb,w,h,pass==7?170:167);
                }else if(pass==9){
                    pixels=localMask(rgb,w,h,24,2);
                }else if(pass==10){
                    pixels=localMask(rgb,w,h,6,-2);
                }else if(pass<15){
                    if(Math.max(w,h)>768)continue;
                    if(enlarged==null)enlarged=doubleGreen(rgb,w,h);
                    int radius=pass==14?4:pass==13?8:5;
                    pixels=localMask(enlarged,2*w,2*h,radius,pass%2==0?-2:2);
                }else{
                    // Retry dense codes at a different pixel spacing. Bound live-frame cost.
                    if(Math.max(w,h)>1280)break;
                    pixels=resampleGreen(rgb,w,h,pass==15?95:125,pass==15?170:172);
                }
                BitMatrix grid=new Detector(pixels).detect(options).getBits();
                // ZXing unmasks and may transpose its input while decoding.
                String text=new Decoder().decode(grid.clone(),options).getText();
                if(text!=null&&!text.isEmpty()){
                    QrCode code=parse(text);
                    code.modules=grid;
                    return code;
                }
            }catch(ReaderException | RuntimeException unreadable){ /* Wait for a clearer view. */ }
        }
        return null;
    }

    // Interpolate small previews so narrow finder rings can be sampled
    // between pixels. Only green is consumed by the local threshold pass.
    private static int[] doubleGreen(int[] rgb,int w,int h){
        int[] out=new int[4*w*h];
        for(int y=0;y<2*h;y++){
            int row=(y/2)*w;
            int other=Math.max(0,Math.min(h-1,y/2+(y%2==0?-1:1)))*w;
            for(int x=0;x<2*w;x++){
                int a=x/2,b=Math.max(0,Math.min(w-1,a+(x%2==0?-1:1)));
                int sum=9*green(rgb[row+a])+3*green(rgb[row+b])
                    +3*green(rgb[other+a])+green(rgb[other+b]);
                out[y*2*w+x]=((sum+8)/16)<<8;
            }
        }
        return out;
    }

    // Compare each pixel with its neighborhood so glare on one finder
    // pattern does not erase the others. Sliding sums need only one row.
    private static BitMatrix localMask(int[] rgb,int w,int h,int radius,int delta){
        BitMatrix mask=new BitMatrix(w,h);
        int[] columns=new int[w];
        int span=2*radius,area=span*span;
        for(int y=0;y<h;y++){
            int row=y*w;
            for(int x=0;x<w;x++){
                columns[x]+=green(rgb[row+x]);
                if(y>=span)columns[x]-=green(rgb[row+x-span*w]);
            }
            if(y<span)continue;
            int sum=0;
            for(int x=0;x<w;x++){
                sum+=columns[x];
                if(x<span)continue;
                sum-=columns[x-span];
                int cx=x-radius,cy=y-radius;
                if((green(rgb[cy*w+cx])+delta)*area<sum)mask.set(cx,cy);
            }
        }
        return mask;
    }

    private static BitMatrix greenMask(int[] rgb,int w,int h,int cutoff){
        BitMatrix mask=new BitMatrix(w,h);
        for(int y=0,i=0;y<h;y++)for(int x=0;x<w;x++,i++){
            if(((rgb[i]>>>8)&255)<cutoff)mask.set(x,y);
        }
        return mask;
    }

    // Bilinear sampling at pixel centers, without allocating another color bitmap.
    private static BitMatrix resampleGreen(int[] rgb,int w,int h,int percent,int cutoff){
        int width=w*percent/100,height=h*percent/100;
        BitMatrix mask=new BitMatrix(width,height);
        int[] left=new int[width],weight=new int[width];
        for(int x=0;x<width;x++){
            int u=Math.max(0,(int)((x+.5)*w*256/width-128));
            left[x]=Math.min(w-2,u>>8);
            weight[x]=Math.min(256,u-256*left[x]);
        }
        for(int y=0;y<height;y++){
            int v=Math.max(0,(int)((y+.5)*h*256/height-128));
            int row=Math.min(h-2,v>>8),b=Math.min(256,v-256*row);
            for(int x=0;x<width;x++){
                int i=row*w+left[x],a=weight[x];
                int top=green(rgb[i])*(256-a)+green(rgb[i+1])*a;
                int bottom=green(rgb[i+w])*(256-a)+green(rgb[i+w+1])*a;
                if(top*(256-b)+bottom*b+32768<cutoff*65536)mask.set(x,y);
            }
        }
        return mask;
    }
    private static int green(int pixel){return (pixel>>>8)&255;}

    // EMV merchant-presented envelopes use decimal tag/length pairs and a final CRC.
    // A matching checksum detects corruption. It does not authenticate the merchant.
    static int checksum(String input){
        int crc=0xffff;
        for(byte b:input.getBytes(StandardCharsets.UTF_8)){
            crc^=(b&255)<<8;
            for(int n=0;n<8;n++)crc=((crc<<1)^((crc&0x8000)!=0?0x1021:0))&65535;
        }
        return crc;
    }
    // Only expose the structured account observed in the merchant template.
    // Never search names, notes or other payment networks for an @ sign.
    private static String merchantId(Map<String,String> fields){
        String prefix="0010A000000524";
        String data=fields.getOrDefault("26","");
        if(!data.startsWith(prefix))return "";
        for(int i=27;i<=51;i++)
            if(fields.getOrDefault(Integer.toString(i),"").contains("@"))return "";
        Set<String> seen=new HashSet<>();
        seen.add("00");
        String id="";
        for(int at=prefix.length();at<data.length();){
            if(at+4>data.length())return "";
            String header=data.substring(at,at+4);
            if(!header.matches("[0-9]{4}")||!seen.add(header.substring(0,2)))return "";
            int length=Integer.parseInt(header.substring(2));
            at+=4;
            if(length==0||length>data.codePointCount(at,data.length()))return "";
            int end=data.offsetByCodePoints(at,length);
            if(header.startsWith("01"))id=data.substring(at,end);
            at=end;
        }
        return id.matches("[A-Za-z0-9._+-]{1,128}@[A-Za-z0-9.-]{1,64}")?id:"";
    }
    private static QrCode merchant(String raw){
        QrCode bad=new QrCode(raw,Kind.DAMAGED,"","");
        Map<String,String> fields=new HashMap<>();
        boolean account=false;
        for(int at=0;at<raw.length();){
            if(at+4>raw.length())return bad;
            String header=raw.substring(at,at+4);
            if(!header.matches("[0-9]{4}"))return bad;
            String tag=header.substring(0,2);
            int length=Integer.parseInt(header.substring(2));
            at+=4;
            if(length==0||length>raw.codePointCount(at,raw.length()))return bad;
            int end=raw.offsetByCodePoints(at,length);
            String value=raw.substring(at,end);
            if(fields.put(tag,value)!=null)return bad;
            int number=Integer.parseInt(tag);
            if(number>=2&&number<=51)account=true;
            if(number==63){
                if(end!=raw.length()||!account||!value.matches("[0-9a-fA-F]{4}")||
                    checksum(raw.substring(0,at))!=Integer.parseInt(value,16))return bad;
                String amount=fields.getOrDefault("54","");
                if(!"356".equals(fields.get("53"))||!amount.matches("[0-9]{1,12}([.][0-9]{1,2})?"))amount="";
                return new QrCode(raw,Kind.MERCHANT,fields.getOrDefault("59","Merchant name unavailable"),amount,merchantId(fields));
            }
            at=end;
        }
        return bad;
    }
    private static boolean unsafe(String value){
        for(int i=0;i<value.length();i++){
            char c=value.charAt(i);
            if(Character.isISOControl(c)||Character.getType(c)==Character.FORMAT||c==0xfffd)return true;
        }
        return false;
    }

    // All unrecognized content is inert text. Never pass a scanned Android intent to the OS.
    static QrCode parse(String raw){
        QrCode text=new QrCode(raw,Kind.TEXT,raw,"");
        if(raw.length()>4096 || raw.indexOf('\\')>=0)return text;
        if(unsafe(raw))return text;
        if(raw.startsWith("000201")&&raw.length()>24)return merchant(raw);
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
                // A plus in a UPI identifier or signature is literal, not a form space.
                String value=URLDecoder.decode(pair[1].replace("+","%2B"),"UTF-8");
                if(params.put(key,value)!=null || unsafe(value))return text;
            }
            String vpa=params.get("pa"), amount=params.getOrDefault("am","");
            if(vpa==null || !vpa.matches("[A-Za-z0-9._+-]{1,128}@[A-Za-z0-9.-]{1,64}"))return text;
            if(!amount.isEmpty() && !amount.matches("[0-9]{1,12}(\\.[0-9]{1,2})?"))return text;
            if(!"INR".equalsIgnoreCase(params.getOrDefault("cu","INR")))return text;
            return new QrCode(raw,Kind.UPI,vpa,amount);
        }catch(Exception invalid){return text;}
    }
}
