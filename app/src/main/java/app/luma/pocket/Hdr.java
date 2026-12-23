package app.luma.pocket;

import java.util.Arrays;

/**
 * Exposure fusion without Android types, so it can be tested on a computer.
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
        int[] map=new int[256];
        Arrays.fill(map,-1);
        for(int v=0;v<256;v++){
            if(count[v]<4)continue;
            int seen=0;
            for(int o=0;o<256;o++){seen+=hist[v][o];if(seen*2>=count[v]){map[v]=o;break;}}
        }
        // Fill gaps by interpolation and keep the curve from going backwards.
        int last=-1;
        for(int v=0;v<256;v++){
            if(map[v]<0)continue;
            if(last>=0)map[v]=Math.max(map[v],map[last]);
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

    private static float exposedness(int v){
        float d=(v-128)/56f;
        return (float)Math.exp(-d*d/2)+.005f;
    }

    private static float[] filter(float[] in,int w,int h,int radius,boolean minimum){
        float[] pass=new float[in.length],out=new float[in.length];
        for(int axis=0;axis<2;axis++){
            float[] src=axis==0?in:pass,dst=axis==0?pass:out;
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                float sum=0,low=Float.MAX_VALUE;
                for(int k=-radius;k<=radius;k++){
                    int xx=axis==0?Math.max(0,Math.min(w-1,x+k)):x;
                    int yy=axis==1?Math.max(0,Math.min(h-1,y+k)):y;
                    float v=src[yy*w+xx];
                    sum+=v;low=Math.min(low,v);
                }
                dst[y*w+x]=minimum?low:sum/(2*radius+1);
            }
        }
        return out;
    }

    /** Smooth per-frame blend weights in 0..1 from small, aligned brightness planes. */
    static float[][] weights(int[][] gray,int w,int h){
        float[][] out=new float[gray.length][];
        for(int k=0;k<gray.length;k++){
            float[] weight=new float[w*h];
            for(int i=0;i<weight.length;i++)weight[i]=exposedness(gray[k][i])*(k==0?1.25f:1);
            if(k>0){
                float[] same=filter(agreement(gray[0],gray[k]),w,h,2,true);
                for(int i=0;i<weight.length;i++)weight[i]*=same[i];
            }
            out[k]=filter(filter(weight,w,h,4,false),w,h,4,false);
        }
        // Smoothing must not carry a bright or dark frame back over something that moved.
        for(int k=1;k<gray.length;k++){
            float[] same=filter(filter(agreement(gray[0],gray[k]),w,h,2,true),w,h,1,false);
            for(int i=0;i<w*h;i++)out[k][i]*=same[i];
        }
        for(int i=0;i<w*h;i++){
            float sum=0;
            for(float[] weight:out)sum+=weight[i];
            if(sum<1e-6f){for(int k=0;k<out.length;k++)out[k][i]=k==0?1:0;}
            else for(float[] weight:out)weight[i]/=sum;
        }
        return out;
    }

    /** Blend one full-size row. Weights are interpolated from their smaller planes. */
    static void mergeRow(int[][] rows,float[][] weights,int sw,int sh,int y,int width,int height,int[] out){
        float fy=Math.max(0,Math.min(sh-1,(y+.5f)*sh/height-.5f));
        int y0=(int)fy,y1=Math.min(sh-1,y0+1);
        float ty=fy-y0;
        for(int x=0;x<width;x++){
            float fx=Math.max(0,Math.min(sw-1,(x+.5f)*sw/width-.5f));
            int x0=(int)fx,x1=Math.min(sw-1,x0+1);
            float tx=fx-x0,r=0,g=0,b=0,sum=0;
            for(int k=0;k<rows.length;k++){
                float[] m=weights[k];
                float top=m[y0*sw+x0]+(m[y0*sw+x1]-m[y0*sw+x0])*tx;
                float bottom=m[y1*sw+x0]+(m[y1*sw+x1]-m[y1*sw+x0])*tx;
                float a=top+(bottom-top)*ty;
                int p=rows[k][x];
                r+=a*(p>>16&255);g+=a*(p>>8&255);b+=a*(p&255);sum+=a;
            }
            out[x]=0xff000000|Math.min(255,(int)(r/sum+.5f))<<16
                |Math.min(255,(int)(g/sum+.5f))<<8|Math.min(255,(int)(b/sum+.5f));
        }
    }
}
