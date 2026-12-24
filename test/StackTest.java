package app.luma.pocket;

import java.util.Random;

public final class StackTest {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static final int W=200,H=120;

    static int scene(int x,int y){return x>=100?180:(y==60?20:60);}

    static int[] shot(Random random,int noise){
        int[] out=new int[W*H];
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            int v=Math.max(0,Math.min(255,(int)Math.round(scene(x,y)+random.nextGaussian()*noise)));
            out[y*W+x]=0xff000000|v*0x010101;
        }
        return out;
    }

    static int[] merge(int[][] frames){
        int n=frames.length-1;
        int[][] ref=new int[3][W];
        int[][][] other=new int[n][3][W];
        float[] gain=new float[n];
        java.util.Arrays.fill(gain,1);
        int[] out=new int[W*H],row=new int[W];
        for(int y=0;y<H;y++){
            for(int j=0;j<3;j++){
                int from=Math.max(0,Math.min(H-1,y+j-1))*W;
                System.arraycopy(frames[0],from,ref[j],0,W);
                for(int k=0;k<n;k++)System.arraycopy(frames[k+1],from,other[k][j],0,W);
            }
            Stack.mergeRow(ref,other,gain,n,W,row);
            System.arraycopy(row,0,out,y*W,W);
        }
        return out;
    }

    static double error(int[] image,int x0,int x1,int y0,int y1){
        double sum=0;
        for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++){
            double d=Hdr.luma(image[y*W+x])-scene(x,y);
            sum+=d*d;
        }
        return Math.sqrt(sum/((x1-x0)*(y1-y0)));
    }

    public static void main(String[] args){
        Random random=new Random(5);
        int[][] frames={shot(random,7),shot(random,7),shot(random,7),shot(random,7)};
        int[] merged=merge(frames);
        double before=error(frames[0],5,95,5,55),after=error(merged,5,95,5,55);
        check(after<before*.62,"noise "+before+" -> "+after);
        long a=0,b=0;
        for(int y=5;y<55;y++)for(int x=5;x<95;x++){a+=Hdr.luma(frames[0][y*W+x]);b+=Hdr.luma(merged[y*W+x]);}
        check(Math.abs(a-b)/4500.0<1,"brightness changed");
        System.out.println("PASS: noise reduced "+before+" -> "+after+" with brightness kept.");

        // Something that moved, and a frame shifted out of line, must not ghost or smear.
        int[] still=shot(new Random(1),0),moved=still.clone(),shifted=new int[W*H];
        for(int y=20;y<50;y++)for(int x=20;x<50;x++)moved[y*W+x]=0xffffffff;
        for(int y=0;y<H;y++)for(int x=0;x<W;x++)shifted[y*W+x]=still[Math.min(H-1,y+3)*W+Math.min(W-1,x+3)];
        int[] result=merge(new int[][]{still,moved,shifted});
        for(int y=2;y<H-2;y++)for(int x=2;x<W-2;x++)
            check(Math.abs(Hdr.luma(result[y*W+x])-scene(x,y))<=12,"ghost at "+x+","+y);
        System.out.println("PASS: moved objects and misaligned edges and lines rejected.");

        int[] grid={2,2,2, 2,30,2, 2,2,2};
        check(Stack.smooth(grid,3,3)[4]==2,"outlier shift kept");
        check(Stack.at(new int[]{0,8,0,8},2,2,50,10,101,21)==4,"interpolation");
        System.out.println("PASS: tile shifts smoothed and interpolated.");
    }
}
