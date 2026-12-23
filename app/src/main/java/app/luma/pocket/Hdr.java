package app.luma.pocket;

import java.util.Arrays;

/**
 * Shadow and highlight recovery without Android types, so it can be tested on a computer.
 * Frame 0 is always the normal exposure and the reference for alignment and motion.
 */
final class Hdr {
    private Hdr(){}

    static int luma(int p){return ((p>>16&255)+2*(p>>8&255)+(p&255))/4;}

    private static int[] half(int[] in,int w,int h){
        int nw=w/2,nh=h/2;
        int[] out=new int[nw*nh];
        for(int y=0;y<nh;y++)for(int x=0;x<nw;x++){
            int i=2*y*w+2*x;
            out[y*nw+x]=(in[i]+in[i+1]+in[i+w]+in[i+w+1]+2)/4;
        }
        return out;
    }

    /** -1, 0 or 1: which way brightness changes. Exposure does not alter the direction of an edge. */
    private static int slope(int from,int to){
        int d=to-from;
        return d>2?1:d<-2?-1:0;
    }

    /**
     * Coarse-to-fine alignment on edge directions, which tolerates exposure differences.
     * Returns {dx,dy} so that other(x+dx,y+dy) shows what ref(x,y) shows.
     */
    static int[] align(int[] ref,int[] other,int w,int h,int levels){
        int[] shift={0,0};
        int reach=6; // The smallest level searches widely; finer levels only correct it.
        if(levels>1 && w>=64 && h>=64){
            shift=align(half(ref,w,h),half(other,w,h),w/2,h/2,levels-1);
            shift[0]*=2;shift[1]*=2;
            reach=2;
        }
        int bestX=shift[0],bestY=shift[1];
        double best=-Double.MAX_VALUE;
        int step=Math.max(1,Math.max(w,h)/600);
        for(int oy=-reach;oy<=reach;oy++)for(int ox=-reach;ox<=reach;ox++){
            int dx=shift[0]+ox,dy=shift[1]+oy;
            long agree=0,total=0;
            for(int y=Math.max(0,-dy);y<Math.min(h-1,h-1-dy);y+=step)
                for(int x=Math.max(0,-dx);x<Math.min(w-1,w-1-dx);x+=step){
                    int i=y*w+x,j=(y+dy)*w+x+dx;
                    int across=slope(ref[i],ref[i+1])*slope(other[j],other[j+1]);
                    int below=slope(ref[i],ref[i+w])*slope(other[j],other[j+w]);
                    agree+=across+below;
                    total+=Math.abs(across)+Math.abs(below);
                }
            if(total<20)continue;
            // Weigh agreement by how much evidence supports it.
            double score=agree/(total+20.0);
            // Prefer no extra movement when two positions match equally well.
            if(score>best+1e-9 || (score>=best-1e-9 && ox==0 && oy==0)){best=score;bestX=dx;bestY=dy;}
        }
        return new int[]{bestX,bestY};
    }

    static int[] shifted(int[] in,int w,int h,int dx,int dy){
        int[] out=new int[w*h];
        for(int y=0;y<h;y++){
            int sy=Math.max(0,Math.min(h-1,y+dy));
            for(int x=0;x<w;x++)out[y*w+x]=in[sy*w+Math.max(0,Math.min(w-1,x+dx))];
        }
        return out;
    }

    /** Expected brightness in another exposure for each reference brightness. */
    static int[] response(int[] ref,int[] other){
        int[][] hist=new int[256][256];
        int[] count=new int[256];
        for(int i=0;i<ref.length;i++){hist[ref[i]][other[i]]++;count[ref[i]]++;}
        // Fit a curve that never goes backwards, weighted by pixel count (pool adjacent violators),
        // so a rare brightness taken over by a moving object cannot drag the rest with it.
        double[] value=new double[256];
        long[] weight=new long[256];
        int[] first=new int[256],end=new int[256];
        int blocks=0;
        for(int v=0;v<256;v++){
            if(count[v]<4)continue;
            int seen=0,median=0;
            for(int o=0;o<256;o++){seen+=hist[v][o];if(seen*2>=count[v]){median=o;break;}}
            value[blocks]=median;weight[blocks]=count[v];first[blocks]=end[blocks]=v;blocks++;
            while(blocks>1&&value[blocks-2]>value[blocks-1]){
                long both=weight[blocks-2]+weight[blocks-1];
                value[blocks-2]=(value[blocks-2]*weight[blocks-2]+value[blocks-1]*weight[blocks-1])/both;
                weight[blocks-2]=both;end[blocks-2]=end[blocks-1];blocks--;
            }
        }
        int[] map=new int[256];
        Arrays.fill(map,-1);
        for(int n=0;n<blocks;n++)
            for(int v=first[n];v<=end[n];v++)map[v]=(int)Math.round(value[n]);
        int last=-1;
        for(int v=0;v<256;v++){
            if(map[v]<0)continue;
            for(int g=last+1;g<v;g++)
                map[g]=last<0?map[v]:map[last]+(map[v]-map[last])*(g-last)/(v-last);
            last=v;
        }
        for(int g=last+1;g<256;g++)map[g]=last<0?g:map[last];
        return map;
    }

    /** 1 where the frame agrees with the reference, falling to 0 where something moved. */
    static float[] agreement(int[] ref,int[] other){
        int[] map=response(ref,other);
        float[] out=new float[ref.length];
        for(int i=0;i<out.length;i++){
            int r=ref[i];
            if(r<6||r>249){out[i]=1;continue;} // The reference cannot judge clipped areas.
            int diff=Math.abs(other[i]-map[r]);
            out[i]=Math.max(0,Math.min(1,(40-diff)/18f));
        }
        return out;
    }

    private static float[] filter(float[] in,int w,int h,boolean minimum){
        float[] out=new float[in.length];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            float sum=0,low=1;
            for(int oy=-1;oy<=1;oy++)for(int ox=-1;ox<=1;ox++){
                float v=in[Math.max(0,Math.min(h-1,y+oy))*w+Math.max(0,Math.min(w-1,x+ox))];
                sum+=v;low=Math.min(low,v);
            }
            out[y*w+x]=minimum?low:sum/9;
        }
        return out;
    }

    /** Smoothed map of where a small, aligned frame shows the same scene as the reference. */
    static float[] trust(int[] ref,int[] other,int w,int h){
        // No erosion: it left an unlifted band beside bright edges.
        return filter(filter(agreement(ref,other),w,h,false),w,h,false);
    }

    private static float ramp(float t){
        t=Math.max(0,Math.min(1,t));
        return t*t*(3-2*t);
    }

    private static void order(int[] v,int a,int b){
        if(v[a]>v[b]){int t=v[a];v[a]=v[b];v[b]=t;}
    }

    /** Median of nine, which ignores isolated dark or bright dots. */
    static int median9(int[] v){
        order(v,1,2);order(v,4,5);order(v,7,8);order(v,0,1);order(v,3,4);order(v,6,7);
        order(v,1,2);order(v,4,5);order(v,7,8);order(v,0,3);order(v,5,8);order(v,4,7);
        order(v,3,6);order(v,1,4);order(v,2,5);order(v,4,7);order(v,4,2);order(v,6,4);
        order(v,4,2);
        return v[4];
    }

    /**
     * Blend one full-size row. rows[k][0..4] are frame k's rows y-2..y+2, and frame 0 is the
     * normal shot, whose mid-tones pass through untouched. A brighter frame helps only in
     * shadows and a darker one only in highlights. Brightness and movement are judged over a
     * small area of similar pixels, so a noisy dot is blended like its surroundings instead of
     * being left behind, while edges stay separate. trust[0] is unused.
     */
    static void mergeRow(int[][][] rows,float[][] trust,int[][] response,int sw,int sh,
                         int y,int width,int height,int[] out){
        float fy=Math.max(0,Math.min(sh-1,(y+.5f)*sh/height-.5f));
        int y0=(int)fy,y1=Math.min(sh-1,y0+1);
        float ty=fy-y0;
        int[][] light=new int[5][width];
        for(int j=0;j<5;j++)for(int x=0;x<width;x++)light[j][x]=luma(rows[0][j][x]);
        int[] nine=new int[9],col=new int[25],row=new int[25];
        for(int x=0;x<width;x++){
            int base=rows[0][2][x];
            out[x]=base;
            for(int j=0;j<3;j++)for(int i=0;i<3;i++)
                nine[j*3+i]=light[j+1][Math.max(0,Math.min(width-1,x+i-1))];
            int guide=median9(nine);
            if(guide>=110&&guide<=170)continue; // Mid-tones are never changed.
            // An isolated dark dot in a shadow is noise. Lines and text have dark neighbours.
            int center=light[2][x];
            if(guide<110&&guide-center>16){
                int alike=0;
                for(int j=1;j<4;j++)for(int i=-1;i<=1;i++)
                    if(Math.abs(light[j][Math.max(0,Math.min(width-1,x+i))]-center)<=12)alike++;
                if(alike<=2){ // Itself and at most one neighbour.
                    int add=(guide-center)*4/5;
                    base=0xff000000|Math.min(255,(base>>16&255)+add)<<16
                        |Math.min(255,(base>>8&255)+add)<<8|Math.min(255,(base&255)+add);
                    out[x]=base;
                }
            }
            int count=0,sum=0;
            for(int j=0;j<5;j++)for(int i=-2;i<=2;i++){
                int xx=Math.max(0,Math.min(width-1,x+i)),v=light[j][xx];
                if(Math.abs(v-guide)<=24){col[count]=xx;row[count]=j;count++;sum+=v;}
            }
            if(count==0)continue;
            int l=(sum+count/2)/count;
            // Ease off towards black, so dark objects keep their depth and contrast.
            float shadow=guide<110?ramp((110-l)/90f)*(.2f+.8f*ramp(l/48f)):0,highlight=guide>170?ramp((l-170)/75f):0;
            if(shadow==0&&highlight==0)continue;
            float r=base>>16&255,g=base>>8&255,b=base&255,dr=0,dg=0,db=0;
            float fx=Math.max(0,Math.min(sw-1,(x+.5f)*sw/width-.5f));
            int x0=(int)fx,x1=Math.min(sw-1,x0+1);
            float tx=fx-x0;
            for(int k=1;k<rows.length;k++){
                int total=0;
                for(int n=0;n<count;n++)total+=luma(rows[k][row[n]][col[n]]);
                int near=(total+count/2)/count;
                // A frame that is brighter here helps shadows; a darker one helps highlights.
                float amount=near>l?shadow*.65f:highlight*.65f;
                if(amount==0)continue;
                float[] map=trust[k];
                float top=map[y0*sw+x0]+(map[y0*sw+x1]-map[y0*sw+x0])*tx;
                float bottom=map[y1*sw+x0]+(map[y1*sw+x1]-map[y1*sw+x0])*tx;
                amount*=top+(bottom-top)*ty;
                if(l>=6&&l<=249) // Clipped reference pixels cannot be checked.
                    amount*=Math.max(0,Math.min(1,(40-Math.abs(near-response[k][l]))/24f));
                int p=rows[k][2][x];
                dr+=amount*((p>>16&255)-r);dg+=amount*((p>>8&255)-g);db+=amount*((p&255)-b);
            }
            out[x]=0xff000000|Math.max(0,Math.min(255,(int)(r+dr+.5f)))<<16
                |Math.max(0,Math.min(255,(int)(g+dg+.5f)))<<8|Math.max(0,Math.min(255,(int)(b+db+.5f)));
        }
    }
}
