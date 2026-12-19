package app.luma.pocket;

/** Preview processing. Work on luminance so colors stay close to the source. */
final class PhotoDetail {
    private static int luma(int p){return ((p>>16&255)+2*(p>>8&255)+(p&255))/4;}
    static long score(int[] pixels,int w,int h){
        long score=0;
        for(int y=2;y<h-2;y+=3)for(int x=2;x<w-2;x+=3){
            int i=y*w+x;
            int dx=luma(pixels[i+1])-luma(pixels[i-1]);
            int dy=luma(pixels[i+w])-luma(pixels[i-w]);
            score+=Math.min(10000,dx*dx+dy*dy);
        }
        return score;
    }
    private static int clamp(int n){return Math.min(255,Math.max(0,n));}
    static void enhance(int[] pixels,int w,int h){
        int[] row=new int[w],prev=new int[w];
        System.arraycopy(pixels,0,prev,0,w);
        for(int y=1;y<h-1;y++){
            System.arraycopy(pixels,y*w,row,0,w);
            for(int x=1;x<w-1;x++){
                int p=row[x],c=luma(p);
                int surrounding=(luma(prev[x])+luma(row[x-1])+luma(row[x+1])+luma(pixels[(y+1)*w+x])+2)/4;
                int d=c-surrounding;
                // Smooth small variations, limit halos around larger transitions.
                int shift=Math.abs(d)<=5?-d/2:Math.max(-12,Math.min(12,d/3));
                pixels[y*w+x]=0xff000000|clamp((p>>16&255)+shift)<<16|
                    clamp((p>>8&255)+shift)<<8|clamp((p&255)+shift);
            }
            int[] tmp=prev;prev=row;row=tmp;
        }
    }
    static int rotation(int sensor,int degrees,boolean front){
        int quadrant=((degrees+45)/90*90)%360;
        return (sensor+(front?-quadrant:quadrant)+360)%360;
    }

    // Work from three original rows. Range weighting limits smoothing across edges.
    static void processRow(int[] up,int[] row,int[] down,int[] out,int strength){
        int width=row.length;
        out[0]=row[0];out[width-1]=row[width-1];
        for(int i=1;i<width-1;i++){
            int p=row[i],c=luma(p);
            int a=luma(up[i])-c,b=luma(down[i])-c,d=luma(row[i-1])-c,e=luma(row[i+1])-c;
            int noise=(near(a)+near(b)+near(d)+near(e))/6;
            int detail=-(a+b+d+e)/4;
            int limit=strength==1?7:strength==2?14:21;
            int boost=Math.abs(detail)<6?0:Math.max(-limit,Math.min(limit,detail*strength/4));
            // A small isolated spike in a flat area is more likely noise than an edge.
            // Check the wider neighborhood before sharpening to protect fine strokes.
            if(i>1&&i<width-2){
                int across=Math.abs(a-b)+Math.abs(d-e);
                int spread=Math.abs(luma(row[i-2])-c)+Math.abs(luma(row[i+2])-c);
                if(across<14&&spread<54&&Math.abs(detail)<24){
                    boost=0;
                    noise=-detail*2/3;
                }else if(across<24&&strength<3){
                    boost/=2;
                }
            }
            int shift=noise+boost+(strength==3?(c-128)/10:0);
            out[i]=0xff000000|clamp((p>>16&255)+shift)<<16|clamp((p>>8&255)+shift)<<8|clamp((p&255)+shift);
        }
    }
    private static int near(int delta){return Math.abs(delta)<=12?delta:0;}
}
