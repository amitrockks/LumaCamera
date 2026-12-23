package app.luma.pocket;

import java.util.Random;

public final class HdrTest {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    static final int W=320,H=240;
    // Textured scene with a dim left half and a very bright right half.
    static float[] scene(){
        float[] s=new float[(W+80)*(H+80)];
        Random random=new Random(7);
        for(int i=0;i<s.length;i++){int x=i%(W+80);s[i]=x<(W+80)/2?30:330;}
        for(int n=0;n<900;n++){
            int x=random.nextInt(W+60),y=random.nextInt(H+60),side=4+random.nextInt(18);
            float gain=.45f+random.nextFloat()*1.1f;
            for(int yy=y;yy<y+side&&yy<H+80;yy++)for(int xx=x;xx<x+side&&xx<W+80;xx++)s[yy*(W+80)+xx]*=gain;
        }
        return s;
    }
    static int[] shot(float[] s,float gain,int dx,int dy){
        int[] out=new int[W*H];
        for(int y=0;y<H;y++)for(int x=0;x<W;x++)
            out[y*W+x]=Math.max(0,Math.min(255,Math.round(s[(y+40-dy)*(W+80)+x+40-dx]*gain)));
        return out;
    }
    static int[] rgb(int[] gray){
        int[] out=new int[gray.length];
        for(int i=0;i<gray.length;i++)out[i]=0xff000000|gray[i]*0x010101;
        return out;
    }
    static int[] merge(int[][] gray){
        float[][] trust=new float[gray.length][];
        int[][] response=new int[gray.length][],colour=new int[gray.length][];
        for(int k=0;k<gray.length;k++){
            colour[k]=rgb(gray[k]);
            if(k>0){trust[k]=Hdr.trust(gray[0],gray[k],W,H);response[k]=Hdr.response(gray[0],gray[k]);}
        }
        int[] result=new int[W*H],row=new int[W];
        int[][] rows=new int[gray.length][W];
        for(int y=0;y<H;y++){
            for(int k=0;k<gray.length;k++)System.arraycopy(colour[k],y*W,rows[k],0,W);
            Hdr.mergeRow(rows,trust,response,W,H,y,W,H,row);
            for(int x=0;x<W;x++)result[y*W+x]=Hdr.luma(row[x]);
        }
        return result;
    }
    static int clipped(int[] g){int n=0;for(int v:g)if(v>=250)n++;return n;}
    static double mean(int[] g,int x0,int x1){
        long sum=0,n=0;
        for(int y=0;y<H;y++)for(int x=x0;x<x1;x++){sum+=g[y*W+x];n++;}
        return (double)sum/n;
    }

    public static void main(String[] args){
        float[] s=scene();
        int[] normal=shot(s,1,0,0);

        // Alignment across exposures, with hand movement in both directions.
        for(int[] move:new int[][]{{0,0},{7,-5},{-11,9},{18,3}})
            for(float gain:new float[]{.25f,2.8f}){
                int[] found=Hdr.align(normal,shot(s,gain,move[0],move[1]),W,H,5);
                check(Math.abs(found[0]-move[0])<=1&&Math.abs(found[1]-move[1])<=1,
                    "alignment "+move[0]+","+move[1]+" gain "+gain+" gave "+found[0]+","+found[1]);
            }
        System.out.println("PASS: alignment across dark and bright exposures.");

        int[] dark=shot(s,.25f,0,0),bright=shot(s,2.8f,0,0);
        int[] merged=merge(new int[][]{normal,dark,bright});
        check(clipped(merged)<clipped(normal)/3,"highlights "+clipped(normal)+" -> "+clipped(merged));
        check(mean(merged,10,W/2-30)>mean(normal,10,W/2-30)+8,"shadows were not lifted");
        System.out.println("PASS: clipped highlights recovered and shadows lifted.");

        // Mid-tones must be exactly the normal shot: nothing to halo or soften.
        for(int i=0;i<merged.length;i++)
            if(normal[i]>=110&&normal[i]<=170)check(merged[i]==normal[i],"mid-tone changed");
        // A misaligned bright frame must not smear edges into dark surroundings.
        int[] edge=new int[W*H],lit=new int[W*H],off=new int[W*H];
        for(int i=0;i<W*H;i++){
            int x=i%W;
            edge[i]=x%40<6?220:30;lit[i]=x%40<6?255:84;off[i]=(x+37)%40<6?255:84;
        }
        int[] good=merge(new int[][]{edge,lit}),bad=merge(new int[][]{edge,off});
        for(int i=0;i<W*H;i++)if(edge[i]==30)check(bad[i]<=good[i]+2,"halo beside an edge");
        System.out.println("PASS: mid-tones untouched and misaligned edges rejected.");

        // Identical input must come back unchanged.
        int[] same=merge(new int[][]{normal,normal.clone(),normal.clone()});
        for(int i=0;i<same.length;i++)check(Math.abs(same[i]-normal[i])<=1,"identical frames changed");

        // A block that appears in only one bracket must not ghost into the result.
        int[] moved=bright.clone();
        for(int y=90;y<150;y++)for(int x=40;x<100;x++)moved[y*W+x]=240;
        // Where something moved, the result should match a merge that never saw that frame.
        int[] with=merge(new int[][]{normal,dark,moved}),without=merge(new int[][]{normal,dark});
        long error=0;
        for(int y=100;y<140;y++)for(int x=50;x<90;x++)error+=Math.abs(with[y*W+x]-without[y*W+x]);
        check(error/1600<=6,"ghost strength "+error/1600);
        System.out.println("PASS: identical frames preserved and moving block suppressed.");
    }
}
