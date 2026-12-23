package app.luma.pocket;

import android.graphics.*;
import java.io.*;

/** Decodes the bracketed JPEGs in pieces and writes one merged JPEG. */
final class HdrPhoto {
    private HdrPhoto(){}
    private static final int STRIP=128;

    private static int[] gray(byte[] jpeg,int sample,int w,int h){
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inSampleSize=sample;options.inScaled=false;
        Bitmap bitmap=BitmapFactory.decodeByteArray(jpeg,0,jpeg.length,options);
        if(bitmap==null)return null;
        if(bitmap.getWidth()!=w||bitmap.getHeight()!=h){
            Bitmap resized=Bitmap.createScaledBitmap(bitmap,w,h,true);
            if(resized!=bitmap)bitmap.recycle();
            bitmap=resized;
        }
        int[] pixels=new int[w*h];bitmap.getPixels(pixels,0,w,0,0,w,h);bitmap.recycle();
        for(int i=0;i<pixels.length;i++)pixels[i]=Hdr.luma(pixels[i]);
        return pixels;
    }

    /** Full-resolution centre crop, used to make the coarse alignment exact. */
    private static int[] crop(BitmapRegionDecoder decoder,int left,int top,int side){
        Bitmap bitmap=decoder.decodeRegion(new Rect(left,top,left+side,top+side),null);
        int[] pixels=new int[side*side];bitmap.getPixels(pixels,0,side,0,0,side,side);bitmap.recycle();
        for(int i=0;i<pixels.length;i++)pixels[i]=Hdr.luma(pixels[i]);
        return pixels;
    }

    private static double mean(int[] values){
        long sum=0;for(int v:values)sum+=v;
        return (double)sum/values.length;
    }

    /**
     * shots[0] is the normal exposure. Returns null when the frames cannot be merged safely,
     * for example when they differ in size, moved too far, or were all exposed alike.
     */
    @SuppressWarnings("deprecation")
    static byte[] render(File dir,byte[][] shots) throws IOException {
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(shots[0],0,shots[0].length,bounds);
        int width=bounds.outWidth,height=bounds.outHeight;
        if(width<1200||height<1200)return null;
        for(byte[] shot:shots){
            BitmapFactory.decodeByteArray(shot,0,shot.length,bounds);
            if(bounds.outWidth!=width||bounds.outHeight!=height)return null;
        }
        Runtime rt=Runtime.getRuntime();
        if((long)width*height>20000000L||(long)width*height*4+48000000L>rt.maxMemory()-rt.totalMemory()+rt.freeMemory())
            return null;

        int sw=width/8,sh=height/8,aw=width/4,ah=height/4,side=1024;
        side=Math.min(side,Math.min(width,height)/8*7);
        int left=(width-side)/2,top=(height-side)/2;
        int count=shots.length;
        BitmapRegionDecoder[] decoders=new BitmapRegionDecoder[count];
        File temp=null;
        Bitmap merged=null;
        try{
            for(int k=0;k<count;k++)decoders[k]=BitmapRegionDecoder.newInstance(shots[k],0,shots[k].length,false);
            int[] reference=gray(shots[0],4,aw,ah),detail=crop(decoders[0],left,top,side);
            int[][] small=new int[count][];
            int[][] shift=new int[count][2];
            small[0]=gray(shots[0],8,sw,sh);
            int kept=1;
            boolean differs=false;
            for(int k=1;k<count;k++){
                int[] coarse=Hdr.align(reference,gray(shots[k],4,aw,ah),aw,ah,5);
                int dx=coarse[0]*4,dy=coarse[1]*4;
                if(Math.abs(dx)>width/25||Math.abs(dy)>height/25)continue;
                // Move the second crop by the coarse estimate, then correct what is left.
                int x=Math.max(0,Math.min(width-side,left+dx)),y=Math.max(0,Math.min(height-side,top+dy));
                int[] fine=Hdr.align(detail,crop(decoders[k],x,y,side),side,side,2);
                dx=x-left+fine[0];dy=y-top+fine[1];
                int[] plane=Hdr.shifted(gray(shots[k],8,sw,sh),sw,sh,Math.round(dx/8f),Math.round(dy/8f));
                float[] same=Hdr.agreement(small[0],plane);
                float total=0;for(float v:same)total+=v;
                if(total<same.length*.6f)continue; // Too much movement to trust this frame.
                differs|=Math.abs(mean(plane)-mean(small[0]))>6;
                shots[kept]=shots[k];decoders[kept]=swap(decoders,k,kept);
                small[kept]=plane;shift[kept][0]=dx;shift[kept][1]=dy;kept++;
            }
            if(kept<2||!differs)return null;

            float[][] trust=new float[kept][];
            int[][] response=new int[kept][];
            for(int k=1;k<kept;k++){
                trust[k]=Hdr.trust(small[0],small[k],sw,sh);
                response[k]=Hdr.response(small[0],small[k]);
            }
            merged=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
            int[][][] rows=new int[kept][5][width];
            int[] out=new int[width],line=new int[width];
            for(int start=0;start<height;start+=STRIP){
                int end=Math.min(height,start+STRIP);
                Bitmap[] strips=new Bitmap[kept];
                int[] origin=new int[kept];
                for(int k=0;k<kept;k++){
                    // Two extra rows on each side for the neighbourhood of the edge rows.
                    int first=Math.max(0,Math.min(height-1,start-2+shift[k][1]));
                    int last=Math.max(first+1,Math.min(height,end+2+shift[k][1]));
                    origin[k]=first;
                    strips[k]=decoders[k].decodeRegion(new Rect(0,first,width,last),null);
                    if(strips[k]==null)throw new IOException("Region unavailable");
                }
                for(int y=start;y<end;y++){
                    for(int k=0;k<kept;k++){
                        // Slide the five-row window down by one, or fill it at the strip start.
                        int from=4;
                        if(y==start)from=0;
                        else{int[] spare=rows[k][0];System.arraycopy(rows[k],1,rows[k],0,4);rows[k][4]=spare;}
                        for(int j=from;j<5;j++){
                            int source=Math.max(0,Math.min(height-1,y+j-2+shift[k][1]));
                            int row=Math.max(0,Math.min(strips[k].getHeight()-1,source-origin[k]));
                            strips[k].getPixels(line,0,width,0,row,width,1);
                            int dx=shift[k][0],at=Math.max(0,dx),to=Math.max(0,-dx),length=width-Math.abs(dx);
                            System.arraycopy(line,at,rows[k][j],to,length);
                            // Repeat the edge pixel where the shifted frame has no data.
                            for(int x=0;x<to;x++)rows[k][j][x]=line[0];
                            for(int x=to+length;x<width;x++)rows[k][j][x]=line[width-1];
                        }
                    }
                    Hdr.mergeRow(rows,trust,response,sw,sh,y,width,height,out);
                    merged.setPixels(out,0,width,0,y,width,1);
                }
                for(Bitmap strip:strips)strip.recycle();
            }
            temp=File.createTempFile("hdr-",".jpg",dir);
            try(FileOutputStream stream=new FileOutputStream(temp)){
                if(!merged.compress(Bitmap.CompressFormat.JPEG,96,stream))return null;
            }
            merged.recycle();merged=null;
            return FullPhoto.withExif(temp,shots[0]);
        }finally{
            if(merged!=null)merged.recycle();
            if(temp!=null)temp.delete();
            for(BitmapRegionDecoder decoder:decoders)if(decoder!=null)decoder.recycle();
        }
    }

    /** Keeps decoder order matching frame order when a frame is dropped. */
    private static BitmapRegionDecoder swap(BitmapRegionDecoder[] all,int from,int to){
        BitmapRegionDecoder wanted=all[from];
        all[from]=all[to];
        return wanted;
    }
}
