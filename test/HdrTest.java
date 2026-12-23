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
        int[][][] rows=new int[gray.length][5][W];
        for(int y=0;y<H;y++){
            for(int k=0;k<gray.length;k++)for(int j=0;j<5;j++)
                System.arraycopy(colour[k],Math.max(0,Math.min(H-1,y+j-2))*W,rows[k][j],0,W);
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

    static double spread(int[] g){
        double m=mean(g,0,W),sum=0;
        for(int v:g)sum+=(v-m)*(v-m);
        return Math.sqrt(sum/g.length);
    }

    public static void main(String[] args){
        Random values=new Random(11);
        for(int n=0;n<20000;n++){
            int[] a=new int[9];for(int i=0;i<9;i++)a[i]=values.nextInt(n%2==0?256:4);
            int[] sorted=a.clone();java.util.Arrays.sort(sorted);
            check(Hdr.median9(a)==sorted[4],"median of nine");
        }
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
        int[] nine=new int[9];
        for(int y=1;y<H-1;y++)for(int x=1;x<W-1;x++){
            for(int j=0;j<9;j++)nine[j]=normal[(y+j/3-1)*W+x+j%3-1];
            int around=Hdr.median9(nine);
            if(around>=110&&around<=170)check(merged[y*W+x]==normal[y*W+x],"mid-tone changed");
        }
        // A misaligned bright frame must not smear edges into dark surroundings.
        int[] edge=new int[W*H],lit=new int[W*H],off=new int[W*H];
        for(int i=0;i<W*H;i++){
            int x=i%W;
            edge[i]=x%40<6?220:30;lit[i]=x%40<6?255:84;off[i]=(x+37)%40<6?255:84;
        }
        int[] good=merge(new int[][]{edge,lit}),bad=merge(new int[][]{edge,off});
        for(int i=0;i<W*H;i++)if(edge[i]==30)check(bad[i]<=good[i]+2,"halo beside an edge");
        System.out.println("PASS: mid-tones untouched and misaligned edges rejected.");

        // Camera noise in a flat shadow must not turn into speckles.
        Random noise=new Random(3);
        int[] flat=new int[W*H],boosted=new int[W*H];
        for(int i=0;i<W*H;i++){
            flat[i]=(int)Math.round(45+noise.nextGaussian()*7);
            boosted[i]=(int)Math.round(95+noise.nextGaussian()*7);
        }
        int[] cleaned=merge(new int[][]{flat,boosted});
        double spreadIn=spread(flat),spreadOut=spread(cleaned);
        System.out.println("shadow noise "+spreadIn+" -> "+spreadOut+", mean "+mean(cleaned,0,W));
        check(spreadOut<=spreadIn,"speckles: noise grew");
        check(mean(cleaned,0,W)>mean(flat,0,W)+25,"noisy shadow not lifted");
        System.out.println("PASS: noisy shadows lifted without speckles.");

        // Isolated dark dots in the normal shot must not stand out after lifting.
        int[] dotted=new int[W*H],plain=new int[W*H];
        for(int i=0;i<W*H;i++){
            dotted[i]=(int)Math.round(45+noise.nextGaussian()*3);
            plain[i]=(int)Math.round(95+noise.nextGaussian()*3);
            if(noise.nextInt(60)==0)dotted[i]=8;
        }
        int[] lifted=merge(new int[][]{dotted,plain});
        double around=mean(lifted,0,W);
        int left=0;
        for(int i=0;i<W*H;i++)if(dotted[i]==8&&around-lifted[i]>20)left++;
        // Three or more touching dark pixels are kept, as they could be real detail.
        check(left<=8,"dark dots left behind: "+left);

        // A dark area must be lifted right up to a bright edge, with no dim band.
        int[] frame=new int[W*H],open=new int[W*H];
        for(int i=0;i<W*H;i++){boolean white=i%W>=200;frame[i]=white?150:30;open[i]=white?240:84;}
        int[] edged=merge(new int[][]{frame,open});
        for(int x=150;x<200;x++)check(Math.abs(edged[120*W+x]-edged[120*W+40])<=2,"dim band at "+x);
        System.out.println("PASS: no leftover dots and no band beside bright edges.");

        // Dots are removed even where the other frame cannot be used; thin lines survive.
        int[] speck=new int[W*H];
        for(int i=0;i<W*H;i++)speck[i]=60;
        speck[50*W+50]=15;
        for(int x=0;x<W;x++)speck[150*W+x]=15;
        int[] tidy=merge(new int[][]{speck});
        check(tidy[50*W+50]>=45,"dot kept: "+tidy[50*W+50]);
        check(tidy[150*W+100]==15,"thin line changed");
        // Deep black stays black.
        int[] black=new int[W*H],grey=new int[W*H];
        java.util.Arrays.fill(black,12);java.util.Arrays.fill(grey,30);
        int deep=merge(new int[][]{black,grey})[120*W+160];
        check(deep<=16,"black turned grey: "+deep);
        System.out.println("PASS: dots removed, thin lines and deep blacks kept.");

        // Identical input must come back unchanged.
        int[] same=merge(new int[][]{normal,normal.clone(),normal.clone()});
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            int i=y*W+x;
            for(int j=0;j<9;j++)nine[j]=normal[Math.max(0,Math.min(H-1,y+j/3-1))*W+Math.max(0,Math.min(W-1,x+j%3-1))];
            // Only an isolated dark dot in a shadow may be brightened.
            int usual=Hdr.median9(nine);
            boolean dot=usual<110&&usual-normal[i]>16&&same[i]>normal[i]&&same[i]<=usual;
            check(dot||Math.abs(same[i]-normal[i])<=1,"identical frames changed");
        }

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
