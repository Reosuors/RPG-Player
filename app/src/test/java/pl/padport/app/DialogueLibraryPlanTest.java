package pl.padport.app;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;

public class DialogueLibraryPlanTest {
    private JSONObject game(int i,String engine){
        return new JSONObject().put("id",String.format(java.util.Locale.ROOT,"%024x",i)).put("engine",engine);
    }
    @Test public void onlyCurrentSupportedGamesAndStableOrderWithoutMutatingTheLibrary(){
        var mv=game(1,"MV");var mz=game(2,"MZ");var legacy=game(3,"VX Ace");
        var input=new ArrayList<>(List.of(legacy,mz,mv,game(2,"MZ"),new JSONObject()));
        var plan=DialogueLibraryPlan.from(input);
        assertEquals(List.of(mz,mv),plan.games());assertEquals(2,plan.unsupported());assertEquals(5,input.size());
    }
    @Test public void libraryWideMeansAllSupportedGamesNotJustTheBatchPickerLimit(){
        var input=new ArrayList<JSONObject>();
        for(int i=0;i<150;i++)input.add(game(i,i%2==0?"MV":"MZ"));
        assertEquals(150,DialogueLibraryPlan.from(input).games().size());
    }
    @Test public void partialOrLimitedPassDoesNotReportComplete(){
        assertTrue(new DialogueWarmup.Result(4,4,4,false).complete());
        assertFalse(new DialogueWarmup.Result(1,4,2,false).complete());
        assertFalse(new DialogueWarmup.Result(4,4,4,true).complete());
    }
}
