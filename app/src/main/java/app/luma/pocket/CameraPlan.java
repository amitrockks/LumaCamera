package app.luma.pocket;

import java.util.*;

/** A Camera2 device or an individual sensor requested through its logical parent. */
final class CameraPlan {
    static final String BACK="environment", FRONT="user", EXTERNAL="external", UNKNOWN="unknown";
    static final String REAR_SCAN="@rear", FULL_SCAN="@all";
    final String parent, sensor, facing, hint;
    CameraPlan(String parent, String sensor, String facing, String hint) {
        this.parent=parent; this.sensor=sensor; this.facing=facing; this.hint=hint;
    }
    String key() {
        // Prefix and length keep opaque IDs distinct from scan commands and from one another.
        return "c"+parent.length()+":"+parent+(sensor==null?"":"#"+sensor);
    }
    String title() {
        String direction=BACK.equals(facing)?"Back":FRONT.equals(facing)?"Front":
            EXTERNAL.equals(facing)?"External":"Camera";
        return direction+" "+(sensor==null ? parent : sensor+" via "+parent);
    }
    int rank() {
        if(!BACK.equals(facing))return FRONT.equals(facing)?4:5;
        if(sensor==null)return "2".equals(parent)?0:1;
        return "2".equals(sensor)?2:3;
    }
    static List<CameraPlan> queue(List<CameraPlan> inputs,String request,String pinned) {
        boolean all=FULL_SCAN.equals(request);
        boolean scan=all||REAR_SCAN.equals(request);
        List<CameraPlan> choices=new ArrayList<>();
        for(CameraPlan item:inputs) {
            if(scan ? (all||BACK.equals(item.facing)) : item.key().equals(request))choices.add(item);
        }
        choices.sort(Comparator.comparingInt(a->a.key().equals(pinned) && BACK.equals(a.facing)?-1:a.rank()));
        return choices;
    }
}
