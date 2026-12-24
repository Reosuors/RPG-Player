package pl.padport.app;
import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class DialogueBatchTest {
    private static JSONObject cmd(int code,String text){return new JSONObject().put("code",code).put("parameters",new JSONArray().put(text));}
    private static JSONObject row(JSONArray list){return new JSONObject().put("list",list);}
    @Test public void collectsStockMapCommonAndTroopSpeechAndChoicesButNotScripts(){
        JSONArray list=new JSONArray().put(cmd(355,"not executable here")).put(new JSONObject().put("code",102).put("parameters",new JSONArray().put(new JSONArray().put("A choice.").put("Another choice."))))
            .put(cmd(101,"")).put(cmd(401," First line.  ")).put(cmd(401,"Second line.")).put(cmd(0,""))
            .put(cmd(401,"Orphan text")).put(cmd(101,"")).put(cmd(401," \\C[1] Colored. \\C[0] "))
            .put(cmd(101,"")).put(cmd(401,"جاهز already Arabic"));
        JSONArray pages=new JSONArray().put(row(list));
        JSONArray events=new JSONArray().put((Object)null).put(new JSONObject().put("pages",pages));
        JSONObject map=new JSONObject().put("events",events);
        Set<String> mz=new LinkedHashSet<>();DialogueBatch.collect("data/Map001.json",map,false,mz,()->false);
        assertEquals(List.of("A choice.","Another choice.","First line.","Second line.","Colored."),new ArrayList<>(mz));
        Set<String> mv=new LinkedHashSet<>();DialogueBatch.collect("data/Troops.json",events,true,mv,()->false);
        assertEquals(List.of("A choice.","Another choice.","First line.","Second line."),new ArrayList<>(mv));
        DialogueBatch.collect("data/CommonEvents.json",new JSONArray().put(row(list)),false,mz,()->false);
        assertEquals(5,mz.size());
    }
    @Test public void checksOutputShapeAndStopsOnDemand(){
        assertTrue(DialogueBatch.valid("مرحبا"));assertFalse(DialogueBatch.valid("مرحبا\\n"));
        assertNotEquals(DialogueBatch.key("a"),DialogueBatch.key("b"));
        Set<String> phrases=new LinkedHashSet<>();DialogueBatch.collect("data/CommonEvents.json",new JSONArray().put(row(new JSONArray().put(cmd(101,"")).put(cmd(401,"Hello")))),false,phrases,()->true);
        assertTrue(phrases.isEmpty());
    }
}
