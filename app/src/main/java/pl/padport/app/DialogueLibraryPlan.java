package pl.padport.app;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.json.JSONObject;

/** Stable snapshot: only titles the local translator actually supports. */
final class DialogueLibraryPlan {
    record Plan(List<JSONObject> games,int unsupported){}
    static Plan from(List<JSONObject> records){
        List<JSONObject> eligible=new ArrayList<>();
        HashSet<String> seen=new HashSet<>();
        int unsupported=0;
        for(JSONObject item:records){
            String id=item.optString("id"),engine=item.optString("engine");
            if(!id.matches("[0-9a-f]{24}")||!("MV".equals(engine)||"MZ".equals(engine))){unsupported++;continue;}
            if(seen.add(id))eligible.add(item);
        }
        return new Plan(java.util.Collections.unmodifiableList(eligible),unsupported);
    }
}
