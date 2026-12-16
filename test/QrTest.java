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
        require(QrCode.read(new int[256*256],256,256)==null,"blank image");
        require(QrCode.read(new int[0],1920,1080)==null,"invalid frame");
        System.out.println("PASS: independent QR images, text, Hindi, links, inverted, rotation, blur, UPI, malformed data and blank frames.");
    }
}
