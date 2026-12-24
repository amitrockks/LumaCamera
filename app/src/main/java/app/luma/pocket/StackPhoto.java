package app.luma.pocket;

import android.graphics.*;
import java.io.*;

/** Lines up same-exposure JPEGs tile by tile and averages them into one. */
final class StackPhoto {
    private StackPhoto(){}
    private static final int STRIP=128,TILE=256;

    private static long sum(int[] values){long total=0;for(int v:values)total+=v;return total;}

    private static int clamp(int v,int high){return Math.max(0,Math.min(high,v));}

    static int[] gray(byte[] jpeg,int sample,int w,int h){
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
        for(int i=0;i<pixels.length;i++)pixels[i]=Align.luma(pixels[i]);
        return pixels;
    }

    /** Full-resolution centre crop, used to make the coarse alignment exact. */
    static int[] crop(BitmapRegionDecoder decoder,int left,int top,int side){
        Bitmap bitmap=decoder.decodeRegion(new Rect(left,top,left+side,top+side),null);
        int[] pixels=new int[side*side];bitmap.getPixels(pixels,0,side,0,0,side,side);bitmap.recycle();
        for(int i=0;i<pixels.length;i++)pixels[i]=Align.luma(pixels[i]);
        return pixels;
    }

    /** shots[0] is the reference. Returns null when no other frame can be used. */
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
        if((long)width*height>20000000L||(long)width*height*4+56000000L>rt.maxMemory()-rt.totalMemory()+rt.freeMemory())
            return null;

        int aw=width/4,ah=height/4,gw=width>height?9:7,gh=width>height?7:9,count=shots.length;
        BitmapRegionDecoder[] decoders=new BitmapRegionDecoder[count];
        Bitmap merged=null;
        File temp=null;
        try{
            for(int k=0;k<count;k++)decoders[k]=BitmapRegionDecoder.newInstance(shots[k],0,shots[k].length,false);
            int[] reference=gray(shots[0],4,aw,ah);
            long brightness=sum(reference);
            int[][] shiftX=new int[count-1][],shiftY=new int[count-1][];
            int[] source=new int[count-1];
            float[] gain=new float[count-1];
            int[][] tiles=new int[gw*gh][];
            for(int gy=0;gy<gh;gy++)for(int gx=0;gx<gw;gx++)
                tiles[gy*gw+gx]=crop(decoders[0],gx*(width-TILE)/(gw-1),gy*(height-TILE)/(gh-1),TILE);
            int frames=0;
            for(int k=1;k<count;k++){
                int[] plane=gray(shots[k],4,aw,ah);
                float ratio=(float)brightness/Math.max(1,sum(plane));
                if(ratio<.85f||ratio>1.18f)continue; // Not the same exposure.
                int[] coarse=Align.align(reference,plane,aw,ah,5);
                int dx=coarse[0]*4,dy=coarse[1]*4;
                if(Math.abs(dx)>width/25||Math.abs(dy)>height/25)continue;
                int[] xs=new int[gw*gh],ys=new int[gw*gh];
                // Each tile corrects what one shift cannot, such as a slight twist of the hand.
                for(int gy=0;gy<gh;gy++)for(int gx=0;gx<gw;gx++){
                    int left=gx*(width-TILE)/(gw-1),top=gy*(height-TILE)/(gh-1);
                    int x=clamp(left+dx,width-TILE),y=clamp(top+dy,height-TILE);
                    int[] fine=Align.align(tiles[gy*gw+gx],crop(decoders[k],x,y,TILE),TILE,TILE,3);
                    int fx=x-left+fine[0],fy=y-top+fine[1];
                    xs[gy*gw+gx]=Math.max(dx-12,Math.min(dx+12,fx));
                    ys[gy*gw+gx]=Math.max(dy-12,Math.min(dy+12,fy));
                }
                shiftX[frames]=Stack.smooth(xs,gw,gh);shiftY[frames]=Stack.smooth(ys,gw,gh);
                gain[frames]=ratio;source[frames]=k;frames++;
            }
            if(frames==0)return null;

            merged=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
            int[][] ref=new int[3][width];
            int[][][] other=new int[frames][3][width];
            int[] out=new int[width],dx=new int[width],dy=new int[width];
            int[] base=new int[width*(STRIP+2)];
            int[][] moved=new int[frames][];
            int[] origin=new int[frames],rowsHeld=new int[frames];
            for(int start=0;start<height;start+=STRIP){
                int end=Math.min(height,start+STRIP);
                int first=Math.max(0,start-1),last=Math.min(height,end+1);
                load(decoders[0],width,first,last,base);
                for(int k=0;k<frames;k++){
                    int low=Integer.MAX_VALUE,high=Integer.MIN_VALUE;
                    for(int v:shiftY[k]){low=Math.min(low,v);high=Math.max(high,v);}
                    origin[k]=clamp(start-1+low,height-1);
                    int stop=Math.max(origin[k]+1,Math.min(height,end+1+high));
                    rowsHeld[k]=stop-origin[k];
                    if(moved[k]==null||moved[k].length<width*rowsHeld[k])moved[k]=new int[width*rowsHeld[k]];
                    load(decoders[source[k]],width,origin[k],stop,moved[k]);
                }
                for(int y=start;y<end;y++){
                    for(int j=0;j<3;j++)
                        System.arraycopy(base,(clamp(y+j-1,height-1)-first)*width,ref[j],0,width);
                    for(int k=0;k<frames;k++){
                        for(int x=0;x<width;x++){
                            dx[x]=Stack.at(shiftX[k],gw,gh,x,y,width,height);
                            dy[x]=Stack.at(shiftY[k],gw,gh,x,y,width,height);
                        }
                        for(int j=0;j<3;j++)for(int x=0;x<width;x++){
                            int row=clamp(clamp(y+j-1+dy[x],height-1)-origin[k],rowsHeld[k]-1);
                            other[k][j][x]=moved[k][row*width+clamp(x+dx[x],width-1)];
                        }
                    }
                    Stack.mergeRow(ref,other,gain,frames,width,out);
                    merged.setPixels(out,0,width,0,y,width,1);
                }
            }
            temp=File.createTempFile("stack-",".jpg",dir);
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

    private static void load(BitmapRegionDecoder decoder,int width,int top,int bottom,int[] pixels) throws IOException {
        Bitmap strip=decoder.decodeRegion(new Rect(0,top,width,bottom),null);
        if(strip==null)throw new IOException("Region unavailable");
        strip.getPixels(pixels,0,width,0,0,width,bottom-top);
        strip.recycle();
    }
}
