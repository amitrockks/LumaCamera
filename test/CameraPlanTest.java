package app.luma.pocket;
import java.util.*;
public class CameraPlanTest {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args) {
        CameraPlan main=new CameraPlan("0",null,CameraPlan.BACK,"");
        CameraPlan other=new CameraPlan("2",null,CameraPlan.BACK,"");
        CameraPlan front=new CameraPlan("1",null,CameraPlan.FRONT,"");
        CameraPlan physical=new CameraPlan("0","2",CameraPlan.BACK,"");
        CameraPlan external=new CameraPlan("3",null,CameraPlan.EXTERNAL,"");
        CameraPlan unknown=new CameraPlan("4",null,CameraPlan.UNKNOWN,"");
        List<CameraPlan> l=Arrays.asList(external,front,physical,main,other,unknown);
        check(CameraPlan.queue(l,CameraPlan.REAR_SCAN,front.key()).equals(Arrays.asList(other,main,physical)));
        check(CameraPlan.queue(l,CameraPlan.REAR_SCAN,physical.key()).get(0)==physical);
        check(CameraPlan.queue(l,CameraPlan.FULL_SCAN,"").size()==6);
        for(CameraPlan c:l)check(CameraPlan.queue(l,c.key(),other.key()).equals(Collections.singletonList(c)));
        check(CameraPlan.queue(l,"missing","").isEmpty());
        check(!new CameraPlan("0#2",null,CameraPlan.BACK,"").key().equals(physical.key()));
        System.out.println("PASS: native camera routing, physical IDs, saved options, scan scopes, stale IDs.");
    }
}
