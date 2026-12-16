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
    static JSONArray json(CameraManager manager) {
        JSONArray cameras=new JSONArray();
        for(CameraPlan c:list(manager))try{
            cameras.put(new JSONObject().put("id",c.key()).put("label",c.title()).put("side",c.facing).put("hint",c.hint));
        }catch(JSONException ignored){}
        return cameras;
    }
}
