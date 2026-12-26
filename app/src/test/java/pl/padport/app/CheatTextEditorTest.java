package pl.padport.app;

import org.json.JSONArray;
import org.junit.Test;
import static org.junit.Assert.*;

public class CheatTextEditorTest {
    @Test public void searchAndMultilinePresetKeepTheirText() throws Exception {
        var search=CheatTextEditor.Request.parse("[17,\"search\",\"Find\",\"آرا\",160]");
        assertNotNull(search);assertEquals("آرا",search.value());
        var preset=CheatTextEditor.Request.parse(new JSONArray().put(18).put("preset").put("Preset").put("{\n  \"s\":1\n}").put(3000).toString());
        assertNotNull(preset);var response=new JSONArray(preset.reply(preset.value()));
        assertEquals(18,response.getInt(0));assertEquals("{\n  \"s\":1\n}",response.getString(1));
    }
    @Test public void cancelIsNotAnEmptyEdit() throws Exception {
        var request=CheatTextEditor.Request.parse("[1,\"number\",\"Amount\",\"100\",24]");
        assertNotNull(request);assertTrue(new JSONArray(request.reply(null)).isNull(1));
        assertEquals("",new JSONArray(request.reply("")).getString(1));
    }
    @Test public void acceptsOnlyLimitedKnownFieldRequests(){
        assertNull(CheatTextEditor.Request.parse("[8,\"password\",\"X\",\"\",12]"));
        assertNull(CheatTextEditor.Request.parse("[2,\"number\",\"m\",\"\",25]"));
        assertNull(CheatTextEditor.Request.parse("[3,\"search\",\"s\",\"long\",2]"));
        assertNull(CheatTextEditor.Request.parse("[0,\"number\",\"m\",\"\",2]"));
    }
}
