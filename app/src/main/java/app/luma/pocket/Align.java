package app.luma.pocket;

/** Frame alignment helpers without Android types. */
final class Align {
    private Align(){}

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
}
