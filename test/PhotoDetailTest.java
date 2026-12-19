package app.luma.pocket;
import java.util.Arrays;
public class PhotoDetailTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static int grey(int value){return 0xff000000|value*0x010101;}
    public static void main(String[] args){
        int[] flat=new int[36*36],edges=new int[36*36],soft=new int[36*36];
        Arrays.fill(flat,grey(80));
        for(int i=0;i<edges.length;i++){
            int x=i%36;
            edges[i]=grey(x<18?50:190);
            soft[i]=grey(Math.max(50,Math.min(190,120+(x-18)*14)));
        }
        check(PhotoDetail.score(edges,36,36)>PhotoDetail.score(soft,36,36));
        check(PhotoDetail.score(flat,36,36)==0);
        PhotoDetail.enhance(flat,36,36);
        for(int p:flat)check(p==grey(80));
        flat[40]=grey(84);
        PhotoDetail.enhance(flat,36,36);
        check(flat[40]==grey(82));
        PhotoDetail.enhance(edges,36,36);
        check((edges[36+17]&255)<50 && (edges[36+18]&255)>190);
        check(edges[0]==grey(50));
        for(int angle=0;angle<360;angle+=90){
            check(PhotoDetail.rotation(90,angle,false)==(90+angle)%360);
            check(PhotoDetail.rotation(270,angle,true)==(630-angle)%360);
        }
        check(PhotoDetail.rotation(90,359,false)==90);
        int[] up=new int[4000],row=new int[4000],down=new int[4000],out=new int[4000];
        Arrays.fill(up,grey(90));Arrays.fill(row,grey(90));Arrays.fill(down,grey(90));
        row[20]=grey(170);row[40]=grey(96);row[60]=grey(109);
        int last=170;
        for(int mode=1;mode<=3;mode++){
            for(int y=1;y<2999;y++)PhotoDetail.processRow(up,row,down,out,mode);
            check((out[20]&255)>last);
            last=out[20]&255;
            check((out[40]&255)<96 && out[0]==row[0] && out[3999]==row[3999]);
            check((out[60]&255)<109);
            check(row[20]==grey(170));
        }
        System.out.println("PASS: 12 MP row processing at all strengths and front/back rotations.");
        System.out.println("PASS: frame ranking, flat color, noise smoothing, edge contrast and borders.");
    }
}
