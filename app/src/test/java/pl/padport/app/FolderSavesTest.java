package pl.padport.app;

import static org.junit.Assert.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.DeflaterOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class FolderSavesTest {
    static byte[] mz(String json) throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(var zip=new DeflaterOutputStream(bytes)){zip.write(json.getBytes(StandardCharsets.UTF_8));}
        return bytes.toString(StandardCharsets.ISO_8859_1).getBytes(StandardCharsets.UTF_8);
    }
    @Test public void recognizesNativeSlotsUnderWwwAndKeepsTheirMetadataAndBytes() throws Exception {
        JSONObject save=new JSONObject();
        for(String key:List.of("system","screen","timer","switches","variables","selfSwitches","actors","party","map","player"))
            save.put(key,new JSONObject().put("@","Game_Object"));
        save.getJSONObject("variables").put("progress",27);
        JSONObject info=new JSONObject().put("title","Snowy's Tale").put("playtime","01:23:45").put("timestamp",4567);
        byte[] raw=mz(save.toString());
        Map<String,byte[]> data=new HashMap<>();
        data.put("www/save/global.rmmzsave",mz(new JSONArray().put(3,info).put(4,info).put(5,new JSONObject().put("title","Wrong title")).toString()));
        data.put("www/save/file3.rmmzsave",raw);
        data.put("www/save/file4.rmmzsave",new byte[]{1,2,3});
        data.put("www/save/file5.rmmzsave",raw);
        data.put("www/save/locale.rmmzsave",raw);
        data.put("www/save/nested/file6.rmmzsave",raw);
        data.put("save/file7.rmmzsave",raw);
        var result=FolderSaves.scan("MZ","Snowy's Tale","www/",data.keySet(),(path,limit)->data.get(path));
        assertEquals(3,result.found());assertEquals(2,result.rejected());
        assertEquals(1,result.slots().length());
        JSONObject slot=result.slots().getJSONObject(0);
        assertEquals(3,slot.getInt("id"));
        assertEquals("01:23:45",slot.getJSONObject("metadata").getString("playtime"));
        byte[] expected=new String(raw,StandardCharsets.UTF_8).getBytes(StandardCharsets.ISO_8859_1);
        assertArrayEquals(expected,Base64.getDecoder().decode(slot.getString("zip")));
        assertEquals(0,FolderSaves.scan("MV","Snowy's Tale","www/",data.keySet(),(path,limit)->data.get(path)).slots().length());
        data.remove("www/save/global.rmmzsave");
        assertEquals(3,FolderSaves.scan("MZ","Snowy's Tale","www/",data.keySet(),(path,limit)->data.get(path)).rejected());
    }
}
