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
    @Test public void mvKeepsNameBoxesActorLookupsAndWaitsOutOfTheModel(){
        JSONArray list=new JSONArray().put(cmd(101,"")).put(cmd(401,"\\n<\\N[3]>Hello \\N[1], we should leave.\\.\\. "))
            .put(cmd(401,"Wait at the gate!")).put(cmd(101,"")).put(cmd(401,"<WordWrap>Enter the room.\\|"))
            .put(cmd(101,"")).put(cmd(401,"No translation for \\PX[13] custom position."))
            .put(cmd(101,"")).put(cmd(401,"Only spoken words. \\! <BR> Still safe."));
        Set<String> mv=new LinkedHashSet<>();
        DialogueBatch.collect("data/CommonEvents.json",new JSONArray().put(row(list)),true,mv,()->false);
        assertEquals(List.of("Hello",", we should leave.","Wait at the gate!","Enter the room.","Only spoken words.","Still safe."),new ArrayList<>(mv));
    }
    @Test public void mvPreparationOnlyPrioritizesBoundedLiteralStartMapExits(){
        JSONArray commands=new JSONArray();
        for(int map:new int[]{5,11,5,8,17,200})commands.put(new JSONObject().put("code",201).put("parameters",new JSONArray().put(0).put(map)));
        commands.put(new JSONObject().put("code",201).put("parameters",new JSONArray().put(1).put(404)));
        JSONObject obj=new JSONObject().put("events",new JSONArray().put(new JSONObject().put("pages",new JSONArray().put(row(commands)))));
        assertEquals(List.of(5,11,8,17),new ArrayList<>(DialogueBatch.nearbyMaps(obj,()->false)));
        assertTrue(DialogueBatch.nearbyMaps(obj,()->true).isEmpty());
    }
    @Test public void englishWithArabicPunctuationIsNotAnAlreadyArabicLine(){
        Set<String> phrases=new LinkedHashSet<>();
        DialogueBatch.add("Wait at the gate؟",phrases);
        DialogueBatch.add("نص موجود already Arabic",phrases);
        assertEquals(Set.of("Wait at the gate؟"),phrases);
        assertFalse(DialogueBatch.valid("Wait at the gate؟"));
    }
    @Test public void doesNotTranslateAuthorCommentsOrPluginCommands(){
        JSONArray commands=new JSONArray().put(cmd(108,"Internal comment.")).put(cmd(408,"Continuation."))
            .put(cmd(356,"Possible overlay label.")).put(cmd(105,"Scroll setting.")).put(cmd(405,"Scrolling text."))
            .put(cmd(101,"")).put(cmd(401,"Visible dialogue."));
        Set<String> phrases=new LinkedHashSet<>();
        DialogueBatch.collect("data/CommonEvents.json", new JSONArray().put(row(commands)),true,phrases,()->false);
        assertEquals(Set.of("Visible dialogue."),phrases);
    }
    @Test public void checksOutputShapeAndStopsOnDemand(){
        assertTrue(DialogueBatch.valid("مرحبا"));assertFalse(DialogueBatch.valid("مرحبا\\n"));
        assertNotEquals(DialogueBatch.key("a"),DialogueBatch.key("b"));
        Set<String> phrases=new LinkedHashSet<>();DialogueBatch.collect("data/CommonEvents.json",new JSONArray().put(row(new JSONArray().put(cmd(101,"")).put(cmd(401,"Hello")))),false,phrases,()->true);
        assertTrue(phrases.isEmpty());
    }
}
