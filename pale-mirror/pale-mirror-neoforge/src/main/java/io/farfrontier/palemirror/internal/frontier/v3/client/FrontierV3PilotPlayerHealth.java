package io.farfrontier.palemirror.internal.frontier.v3.client;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;
/** Read-only client packet state. This observer cannot cause or confirm a domain damage outcome. */
final class FrontierV3PilotPlayerHealth {
    private final Map<String,Float> observations=new HashMap<>();
    void clear(){observations.clear();}
    boolean reached(float health,JsonObject action) {
        Float baseline=action.has("minimumFrom")?observations.get(action.get("minimumFrom").getAsString()):null;
        if(action.has("minimumFrom") && baseline==null)throw new IllegalArgumentException("missing player health observation");
        Float upper=action.has("belowFrom")?observations.get(action.get("belowFrom").getAsString()):null;
        if(action.has("belowFrom") && upper==null)throw new IllegalArgumentException("missing player health observation");
        boolean result=(!action.has("minimum") || health>=action.get("minimum").getAsDouble())
                && (!action.has("maximum") || health<=action.get("maximum").getAsDouble())
                && (baseline==null || health>=baseline) && (upper==null || health<upper);
        if(result){
            if(action.has("captureAs")){
                var key=action.get("captureAs").getAsString();
                if(observations.size()>=64 || observations.putIfAbsent(key,health)!=null)
                    throw new IllegalArgumentException("duplicate or excessive player health observation");
            }
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_PILOT player_health value={} minimum={} maximum={} captureAs={} minimumFrom={} baseline={} belowFrom={} upper={}",
                    health,action.get("minimum"),action.get("maximum"),action.get("captureAs"),action.get("minimumFrom"),baseline,action.get("belowFrom"),upper);
        }
        return result;
    }
}
