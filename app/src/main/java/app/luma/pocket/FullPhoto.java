package app.luma.pocket;

import android.graphics.*;
import android.media.ExifInterface;
import java.io.*;

final class FullPhoto {
    private static final String[] TAGS={"Orientation","Make","Model","DateTime","DateTimeOriginal",
        "ExposureTime","FNumber","ISOSpeedRatings","FocalLength","FocalLengthIn35mmFilm",
        "Flash","WhiteBalance","ExposureBiasValue","OffsetTimeOriginal"};

    static byte[] render(File dir,byte[] input,int strength,int width,int height) throws IOException {
        // One mutable bitmap, four scanlines and a temporary file for EXIF rewriting.
        long pixels=(long)width*height;
        Runtime rt=Runtime.getRuntime();
        if(pixels>20000000L||pixels*4+32000000L>rt.maxMemory()-rt.totalMemory()+rt.freeMemory())
            return null;
        File temp=File.createTempFile("detail-",".jpg",dir);
        try{
            BitmapFactory.Options opt=new BitmapFactory.Options();
            opt.inMutable=true;opt.inPreferredConfig=Bitmap.Config.ARGB_8888;
            Bitmap bitmap=BitmapFactory.decodeByteArray(input,0,input.length,opt);
            if(bitmap==null)return null;
            try(FileOutputStream stream=new FileOutputStream(temp)){
                if(bitmap.getWidth()!=width||bitmap.getHeight()!=height||width<3||height<3)return null;
                int[] up=new int[width],row=new int[width],down=new int[width],out=new int[width];
                bitmap.getPixels(up,0,width,0,0,width,1);
                bitmap.getPixels(row,0,width,0,1,width,1);
                for(int y=1;y<height-1;y++){
                    bitmap.getPixels(down,0,width,0,y+1,width,1);
                    PhotoDetail.processRow(up,row,down,out,strength);
                    bitmap.setPixels(out,0,width,0,y,width,1);
                    int[] spare=up;up=row;row=down;down=spare;
                }
                if(!bitmap.compress(Bitmap.CompressFormat.JPEG,96,stream))return null;
            }finally{bitmap.recycle();}
            return withExif(temp,input);
        }finally{temp.delete();}
    }

    /** Copies selected camera metadata onto a rendered JPEG and returns its bytes. */
    static byte[] withExif(File temp,byte[] source) throws IOException {
        ExifInterface src=new ExifInterface(new ByteArrayInputStream(source));
        ExifInterface dst=new ExifInterface(temp.getAbsolutePath());
        for(String tag:TAGS){
            String value=src.getAttribute(tag);
            if(value!=null)dst.setAttribute(tag,value);
        }
        dst.saveAttributes();
        if(temp.length()<=0||temp.length()>48000000L)return null;
        byte[] data=new byte[(int)temp.length()];
        try(DataInputStream file=new DataInputStream(new FileInputStream(temp))){file.readFully(data);}
        return data;
    }
}
