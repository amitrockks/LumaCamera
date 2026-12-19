package app.luma.pocket;

import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;

public final class QrTest {
    static void require(boolean ok,String msg){
        if(!ok)throw new AssertionError(msg);
    }
    static QrCode read(BufferedImage b){
        int w=b.getWidth(),h=b.getHeight();
        return QrCode.read(b.getRGB(0,0,w,h,null,0,w),w,h);
    }
    static QrCode fixture(String file)throws IOException{
        QrCode c=read(ImageIO.read(new File("test/fixtures",file)));
        require(c!=null,file+" unreadable");return c;
    }
    static void verifyExport(QrCode c)throws Exception{
        require(c!=null&&c.hasImage(),"sampled symbol");
        int[] pixels=c.verifiedTile(960);
        BufferedImage image=new BufferedImage(960,960,BufferedImage.TYPE_INT_RGB);
        image.setRGB(0,0,960,960,pixels,0,960);
        ByteArrayOutputStream png=new ByteArrayOutputStream();
        ImageIO.write(image,"png",png);
        QrCode saved=read(ImageIO.read(new ByteArrayInputStream(png.toByteArray())));
        require(saved!=null&&saved.raw.equals(c.raw)&&saved.kind==c.kind,"export changed payload");
    }
    static void testPayload(String value,QrCode.Kind expected)throws Exception{
        com.google.zxing.common.BitMatrix grid=new com.google.zxing.qrcode.QRCodeWriter().encode(
            value,com.google.zxing.BarcodeFormat.QR_CODE,1024,1024);
        int[] rgb=new int[1024*1024];
        for(int y=0;y<1024;y++)for(int x=0;x<1024;x++)rgb[y*1024+x]=grid.get(x,y)?0xff000000:0xffffffff;
        QrCode c=QrCode.read(rgb,1024,1024);
        require(c!=null&&c.kind==expected&&value.equals(c.raw),"generated QR classification");
        verifyExport(c);
    }
    public static void main(String[] args)throws Exception{
        if(args.length==1&&"stdin".equals(args[0])){
            QrCode result=read(ImageIO.read(System.in));
            if(result!=null)System.out.print(result.raw);
            return;
        }
        require(fixture("plain.png").raw.equals("Luma QR test 2048"),"plain text");
        require(fixture("hindi.png").raw.equals("नमस्ते Luma"),"Unicode");
        for(String file:Arrays.asList("url.png","inverted.png","blur.jpg")){
            QrCode c=fixture(file);
            require(c.kind==QrCode.Kind.WEB && c.primary.equals("example.org") &&
                c.raw.equals("https://example.org/luma?test=1"),file);
        }
        QrCode payment=fixture("upi.png");
        require(payment.kind==QrCode.Kind.UPI && payment.primary.equals("demo@example") &&
            payment.amount.equals("1.00"),"UPI");
        require(QrCode.parse("upi://pay?pa=abc@xyz").kind==QrCode.Kind.UPI,"open amount");
        for(String raw:Arrays.asList(
            "hello", "WIFI:T:WPA;S:Test;P:example;;","javascript:alert(1)","file:///local",
            "content://media/images","intent://sample","https://me@example.org/",
            "https://example.org/\n","https://example.org/\u202e","https://example.org\\fake",
            "upi://pay?pa=x@bank&pa=y@bank","upi://pay?pa=example&am=9","upi://pay?pa=x@bank&am=-3",
            "upi://pay?pa=x@bank&cu=USD","upi://mandate?pa=x@bank","upi://pay?pn=Unknown"))
            require(QrCode.parse(raw).kind==QrCode.Kind.TEXT,"unexpected action for "+raw);
        require(QrCode.checksum("123456789")==0x29b1,"CRC check vector");
        String prefix="00020101021126080004TEST520400005303356540512.345802IN5904DEMO6004CITY6304";
        String merchant=prefix+String.format(Locale.ROOT,"%04X",QrCode.checksum(prefix));
        QrCode m=QrCode.parse(merchant);
        require(m.kind==QrCode.Kind.MERCHANT&&"DEMO".equals(m.primary)&&"12.34".equals(m.amount),"merchant fields");
        require(QrCode.parse(merchant.replace("DEMO","EDIT")).kind==QrCode.Kind.DAMAGED,"CRC mismatch");
        require(QrCode.parse(merchant.substring(0,merchant.length()-2)).kind==QrCode.Kind.DAMAGED,"truncation");
        require(QrCode.parse(merchant.replace("5904","5999")).kind==QrCode.Kind.DAMAGED,"field size");
        require(QrCode.parse("upi://pay?pa=demo@example&am=1&AM=9").kind==QrCode.Kind.TEXT,"ambiguous amount");
        require(QrCode.parse("upi://pay?pa=demo@example&pn=%E2%80%AE").kind==QrCode.Kind.TEXT,"encoded bidi");
        String account="0010A0000005240112demo@example";
        for(String data:new String[]{account,account+"0112evil@example",account+"0199x",
                account.replace("524","525"),account.replace("@"," ")}){
            String body=prefix.replace("26080004TEST","26"+data.length()+data);
            String payload=body+String.format(Locale.ROOT,"%04X",QrCode.checksum(body));
            QrCode parsed=QrCode.parse(payload);
            require(parsed.kind==QrCode.Kind.MERCHANT&&parsed.upiId.equals(data.equals(account)?"demo@example":""),"merchant ID selection");
            require(QrCode.parse(payload.replace("demo","edit")).upiId.isEmpty(),"damaged account");
        }
        for(String other:new String[]{account,account.replace("@","X")}){
            String body=prefix.replace("26080004TEST","2630"+account+"2730"+other);
            QrCode parsed=QrCode.parse(body+String.format(Locale.ROOT,"%04X",QrCode.checksum(body)));
            require(parsed.upiId.equals(other.contains("@")?"":"demo@example"),"multiple accounts");
        }
        require(QrCode.parse("upi://pay?pa=demo%40example").upiId.equals("demo@example"),"standard ID");
        testPayload(merchant,QrCode.Kind.MERCHANT);
        // Equal ZXing luminance, distinct green levels. Only the fallback sees the rings.
        var symbol=new com.google.zxing.qrcode.QRCodeWriter().encode(merchant,com.google.zxing.BarcodeFormat.QR_CODE,512,512);
        int[] color=new int[512*512];
        for(int y=0;y<512;y++)for(int x=0;x<512;x++)color[y*512+x]=symbol.get(x,y)?0xffb4a0b4:0xffa0b4a0;
        QrCode recovered=QrCode.read(color,512,512);
        require(recovered!=null&&merchant.equals(recovered.raw),"low contrast merchant");
        verifyExport(recovered);
        // Simulate uneven illumination across a printed symbol.
        for(int y=0;y<512;y++)for(int x=0;x<512;x++){
            int level=35+x*130/512+(symbol.get(x,y)?0:55);
            color[y*512+x]=0xff000000|level*0x010101;
        }
        QrCode uneven=QrCode.read(color,512,512);
        require(uneven!=null&&merchant.equals(uneven.raw),"uneven lighting");
        verifyExport(uneven);
        testPayload("upi://pay?pa=demo%40example&pn=Demo%20Shop&tr=TEST&am=2.00&cu=INR&sign=a+b%2Fc%3D",QrCode.Kind.UPI);
        testPayload("TEST-"+String.join("",Collections.nCopies(95,"A9bD14z!x=")),QrCode.Kind.TEXT);
        for(String file:Arrays.asList("upi.png","inverted.png","hindi.png","blur.jpg"))verifyExport(fixture(file));
        System.out.println("PASS: merchant TLV, CRC, rejected malformed input and PNG round trips for 7 symbols.");
        require(QrCode.read(new int[256*256],256,256)==null,"blank image");
        require(QrCode.read(new int[0],1920,1080)==null,"invalid frame");
        System.out.println("PASS: independent QR images, text, Hindi, links, inverted, rotation, blur, UPI, malformed data and blank frames.");
    }
}
