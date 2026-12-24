package app.luma.pocket;

/**
 * Averages same-exposure frames to reduce noise, without Android types. Frame 0 is the reference.
 * Tone and colour stay the same; places that moved or did not line up keep the reference.
 */
final class Stack {
    private Stack(){}

    /** Median filter over a grid of shifts, so one featureless tile cannot wander on its own. */
    static int[] smooth(int[] grid,int gw,int gh){
        int[] out=new int[grid.length],nine=new int[9];
        for(int y=0;y<gh;y++)for(int x=0;x<gw;x++){
            for(int j=0;j<9;j++)nine[j]=grid[Math.max(0,Math.min(gh-1,y+j/3-1))*gw+Math.max(0,Math.min(gw-1,x+j%3-1))];
            out[y*gw+x]=Align.median9(nine);
        }
        return out;
    }

    /** Value at a pixel from grid points spread evenly from edge to edge. */
    static int at(int[] grid,int gw,int gh,int x,int y,int width,int height){
        float gx=(float)x*(gw-1)/Math.max(1,width-1),gy=(float)y*(gh-1)/Math.max(1,height-1);
        int x0=Math.min(gw-1,(int)gx),y0=Math.min(gh-1,(int)gy),x1=Math.min(gw-1,x0+1),y1=Math.min(gh-1,y0+1);
        float tx=gx-x0,ty=gy-y0;
        float top=grid[y0*gw+x0]+(grid[y0*gw+x1]-grid[y0*gw+x0])*tx;
        float bottom=grid[y1*gw+x0]+(grid[y1*gw+x1]-grid[y1*gw+x0])*tx;
        return Math.round(top+(bottom-top)*ty);
    }

    /**
     * Blend one row. ref holds rows y-1..y+1 of the reference. other[k] holds the same three rows
     * of frame k already moved into place. A frame counts fully where its 3x3 brightness matches
     * the reference and not at all where it clearly differs. gain corrects small flicker.
     */
    static void mergeRow(int[][] ref,int[][][] other,float[] gain,int frames,int width,int[] out){
        int[][] base=new int[3][width];
        for(int j=0;j<3;j++)for(int x=0;x<width;x++)base[j][x]=Align.luma(ref[j][x]);
        float[] r=new float[width],g=new float[width],b=new float[width],total=new float[width];
        for(int x=0;x<width;x++){
            int p=ref[1][x];
            r[x]=p>>16&255;g[x]=p>>8&255;b[x]=p&255;total[x]=1;
        }
        float[] column=new float[width];
        for(int k=0;k<frames;k++){
            for(int x=0;x<width;x++){
                float sum=0;
                for(int j=0;j<3;j++)sum+=Align.luma(other[k][j][x])*gain[k]-base[j][x];
                column[x]=sum;
            }
            for(int x=0;x<width;x++){
                float difference=Math.abs(column[Math.max(0,x-1)]+column[x]+column[Math.min(width-1,x+1)])/9;
                float weight=Math.max(0,Math.min(1,(18-difference)/9));
                if(weight==0)continue;
                int p=other[k][1][x];
                r[x]+=weight*Math.min(255,(p>>16&255)*gain[k]);
                g[x]+=weight*Math.min(255,(p>>8&255)*gain[k]);
                b[x]+=weight*Math.min(255,(p&255)*gain[k]);
                total[x]+=weight;
            }
        }
        for(int x=0;x<width;x++)
            out[x]=0xff000000|(int)(r[x]/total[x]+.5f)<<16|(int)(g[x]/total[x]+.5f)<<8|(int)(b[x]/total[x]+.5f);
    }
}
