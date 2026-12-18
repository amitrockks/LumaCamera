package app.luma.pocket;

import android.media.MediaRecorder;
import android.util.Base64;
import java.io.*;

/** One private AAC-LC recording. The temporary file has no path while in use. */
final class Soundtrack {
    private MediaRecorder recorder;
    private RandomAccessFile file;
    private final byte[] buffer=new byte[96*1024];

    synchronized boolean start(File cache){
        clear();
        try{
            File tmp=File.createTempFile("luma-", ".aac",cache);
            try {file=new RandomAccessFile(tmp,"rw");}
            finally {if(!tmp.delete())throw new IOException("Could not unlink temporary file");}
            recorder=new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioChannels(1);
            recorder.setAudioSamplingRate(48000);
            recorder.setAudioEncodingBitRate(96000);
            recorder.setOutputFile(file.getFD());
            recorder.prepare();
            recorder.start();
            return true;
        }catch(IOException|RuntimeException failure){clear();return false;}
    }
    synchronized void stop(){
        if(recorder==null)return;
        try {recorder.stop();}
        catch(RuntimeException failure){closeFile();}
        finally {release();}
    }
    synchronized int rewind(){
        stop();
        try {
            if(file!=null&&file.length()>0&&file.length()<=32L*1024*1024){
                file.seek(0);
                return (int)file.length();
            }
        }catch(IOException ignored){}
        closeFile();
        return 0;
    }
    synchronized String read(){
        try {
            if(file!=null&&recorder==null){
                int n=file.read(buffer);
                if(n>0)return Base64.encodeToString(buffer,0,n,Base64.NO_WRAP);
            }
        }catch(IOException ignored){}
        closeFile();
        return "";
    }
    private void release(){
        if(recorder!=null){
            try {recorder.release();}catch(RuntimeException ignored){}
            recorder=null;
        }
    }
    private void closeFile(){
        if(file!=null)try{file.close();}catch(IOException ignored){}
        file=null;
    }
    synchronized void clear(){release();closeFile();}
}
