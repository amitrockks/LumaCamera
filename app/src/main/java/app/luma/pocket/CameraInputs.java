package app.luma.pocket;

import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import java.util.*;
import org.json.*;

final class CameraInputs {
    static CameraCharacteristics info(CameraManager manager,String id) {
        try { return manager.getCameraCharacteristics(id); }
        catch(Exception unavailable) { return null; }
    }
    private static String facing(CameraCharacteristics info,String fallback){
        try{
            Integer f=info.get(CameraCharacteristics.LENS_FACING);
            if(f!=null) {
                if(f==CameraCharacteristics.LENS_FACING_BACK)return CameraPlan.BACK;
                if(f==CameraCharacteristics.LENS_FACING_FRONT)return CameraPlan.FRONT;
                if(f==CameraCharacteristics.LENS_FACING_EXTERNAL)return CameraPlan.EXTERNAL;
            }
        }catch(RuntimeException ignored){}
        return fallback;
    }
    private static String focal(CameraCharacteristics info){
        try{
            float[] f=info.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            if(f!=null && f.length>0 && f[0]>0)return String.format(Locale.US," · %.1f mm",f[0]);
        }catch(RuntimeException ignored){}
        return "";
    }
    // Metadata only. Do not open any device while the user is browsing the menu.
    static List<CameraPlan> list(CameraManager manager) {
        List<CameraPlan> result=new ArrayList<>();
        String[] ids;
        try { ids=manager.getCameraIdList(); } catch(Exception e){return result;}
        for(String id:ids) {
            CameraCharacteristics parent=info(manager,id);
            String side=facing(parent,CameraPlan.UNKNOWN);
            Set<String> children=new TreeSet<>();
            if(parent!=null)try {children.addAll(parent.getPhysicalCameraIds());}catch(Exception ignored){}
            String note=parent==null?"Details unavailable":children.isEmpty()?"Android camera"+focal(parent):"Camera group · "+children.size()+" lenses";
            result.add(new CameraPlan(id,null,side,note));
            for(String sensor:children){
                CameraCharacteristics child=info(manager,sensor);
                result.add(new CameraPlan(id,sensor,facing(child,side),"Individual lens"+focal(child)));
            }
        }
        result.sort(Comparator.comparingInt(CameraPlan::rank));
        return result;
    }
    private static String specifications(CameraManager manager,CameraPlan plan){
        CameraCharacteristics c=info(manager,plan.sensor==null?plan.parent:plan.sensor);
        if(c==null)return "Details unavailable";
        List<String> parts=new ArrayList<>();
        try{
            Integer level=c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL);
            String[] levels={"Limited","Full","Legacy","Level 3","External"};
            if(level!=null&&level>=0&&level<levels.length)parts.add(levels[level]);
            Integer angle=c.get(CameraCharacteristics.SENSOR_ORIENTATION);
            if(angle!=null)parts.add("Sensor "+angle+"°");
            Boolean flash=c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            if(flash!=null)parts.add(flash?"Flash available":"No flash");
            int[] modes=c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
            if(modes!=null){
                boolean af=false;
                for(int m:modes)if(m>=1&&m<=4)af=true;
                Float distance=c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
                parts.add(distance!=null&&distance==0?"Fixed focus":af?"Autofocus":"No autofocus listed");
            }
            Float zoom=c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            if(zoom!=null)parts.add("Digital zoom up to "+zoom+"×");
            android.util.Range<Integer>[] fps=c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            if(fps!=null&&fps.length>0){
                int max=0;
                for(android.util.Range<Integer> r:fps)max=Math.max(max,r.getUpper());
                parts.add("AE up to "+max+" fps");
            }
            android.hardware.camera2.params.StreamConfigurationMap map=c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            android.util.Size[] sizes=map==null?null:map.getOutputSizes(android.graphics.ImageFormat.JPEG);
            if(sizes!=null&&sizes.length>0){
                android.util.Size best=Collections.max(Arrays.asList(sizes),Comparator.comparingLong(s->(long)s.getWidth()*s.getHeight()));
                parts.add("Max JPEG "+best);
            }
        }catch(RuntimeException ignored){}
        return parts.isEmpty()?"Details unavailable":String.join(" · ",parts);
    }
    static JSONArray json(CameraManager manager) {
        JSONArray cameras=new JSONArray();
        for(CameraPlan c:list(manager))try{
            cameras.put(new JSONObject().put("id",c.key()).put("label",c.title()).put("side",c.facing).put("hint",c.hint).put("specs",specifications(manager,c)));
        }catch(JSONException ignored){}
        return cameras;
    }
}
