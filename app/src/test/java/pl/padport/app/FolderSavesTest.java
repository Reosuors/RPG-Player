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
        assertEquals(4,result.found());assertEquals(3,result.rejected());
        assertEquals(1,result.slots().length());
        JSONObject slot=result.slots().getJSONObject(0);
        assertEquals(3,slot.getInt("id"));
        assertEquals("01:23:45",slot.getJSONObject("metadata").getString("playtime"));
        byte[] expected=new String(raw,StandardCharsets.UTF_8).getBytes(StandardCharsets.ISO_8859_1);
        assertArrayEquals(expected,Base64.getDecoder().decode(slot.getString("zip")));
        assertEquals(0,FolderSaves.scan("MV","Snowy's Tale","www/",data.keySet(),(path,limit)->data.get(path)).slots().length());
        data.remove("www/save/global.rmmzsave");
        assertEquals(4,FolderSaves.scan("MZ","Snowy's Tale","www/",data.keySet(),(path,limit)->data.get(path)).rejected());
    }
    private static byte[] mv(String name) throws Exception {
        try(var input=FolderSavesTest.class.getResourceAsStream("/mv-save/"+name+".rpgsave")){return input.readAllBytes();}
    }
    @Test public void decodesNativeMvCompressionWithBoundedUnicodeOutput() throws Exception {
        String raw=new String(mv("unicode"),StandardCharsets.US_ASCII).trim();
        assertEquals("اختبار 🎮 middle and end.",MvSaveCompression.decode(raw,100));
        assertThrows(java.io.IOException.class,()->MvSaveCompression.decode(raw,5));
        assertThrows(java.io.IOException.class,()->MvSaveCompression.decode(raw.substring(0,6),100));
    }
    @Test public void scansMvIndexedAndIndexlessFoldersWithoutMergingAmbiguousCopies() throws Exception {
        Map<String,byte[]> data=new HashMap<>();byte[] index=mv("index"),raw=mv("slot");
        data.put("www/save/global.rpgsave",index);data.put("www/save/file1.rpgsave",raw);data.put("www/save/file2.rpgsave",raw);
        data.put("www/save/file8.rpgsave",raw);data.put("www/save/file7.rpgsave",mv("malicious"));
        data.put("www/saves/file2.rpgsave",raw);data.put("www/saves/file3.rpgsave",raw);
        data.put("save/file4.rpgsave",raw);data.put("save/global.rpgsave",new byte[]{1,2});
        data.put("saves/file5.rpgsave",raw);data.put("saves/file6.rpgsave",new byte[]{1,2});
        data.put("saves/config.rpgsave",raw);data.put("saves/file0.rpgsave",raw);data.put("save/subdir/file9.rpgsave",raw);
        var result=FolderSaves.scanMv("Fixture MV","www/",data.keySet(),(path,limit)->data.get(path),1572,id->id==5);
        Set<Integer> ids=new TreeSet<>();for(int i=0;i<result.slots().length();i++)ids.add(result.slots().getJSONObject(i).getInt("id"));
        assertEquals(Set.of(1,3,5,8),ids);assertEquals(9,result.found());assertEquals(5,result.rejected());
        for(int i=0;i<result.slots().length();i++){
            var slot=result.slots().getJSONObject(i);assertEquals("Fixture MV",slot.getJSONObject("metadata").getString("title"));
            assertEquals("00:08:22",slot.getJSONObject("metadata").getString("playtime"));
            assertEquals(new String(raw,StandardCharsets.US_ASCII).trim(),slot.getString("mv"));
        }
        assertEquals(1,FolderSaves.scanMv("Fixture MV","www/",data.keySet(),(path,limit)->data.get(path),7,id->id==5).slots().length());
        assertEquals(1,FolderSaves.scanMv("Fixture MV","www/",data.keySet(),(path,limit)->data.get(path),1572,id->false).slots().length());
        assertEquals(0,FolderSaves.scan("MZ","Fixture MV","www/",data.keySet(),(path,limit)->data.get(path)).slots().length());
    }
    @Test public void scansDotSaveDirectoriesAndRecoversOnlyMissingMvIndexEntries() throws Exception {
        byte[] raw=mv("slot"),index=mv("index");
        Map<String,byte[]> files=new HashMap<>();
        files.put("www/.Save/global.rpgsave",index);
        files.put("www/.Save/file1.rpgsave",raw);
        files.put("www/.Save/file3.rpgsave",raw);
        files.put("www/.Save/file8.rpgsave",raw);
        files.put("www/.Save/file9.rpgsave",raw);
        files.put(".saves/file4.rpgsave",raw);
        var ok=FolderSaves.scanMv("Fixture MV","www/",files.keySet(),(path,limit)->files.get(path),1572,id->id==5);
        Set<Integer> ids=new TreeSet<>();for(int i=0;i<ok.slots().length();i++)ids.add(ok.slots().getJSONObject(i).getInt("id"));
        // 8 carries an index entry claiming another title; the payload still proves itself, so it is kept.
        assertEquals(Set.of(1,3,4,8,9),ids);
        var mismatch=FolderSaves.scanMv("Fixture MV","www/",files.keySet(),(path,limit)->files.get(path),3000,id->id==5);
        assertEquals(2,mismatch.slots().length());
        assertEquals(1,mismatch.slots().getJSONObject(0).getInt("id"));
        assertEquals(3,mismatch.slots().getJSONObject(1).getInt("id"));
    }
    @Test public void recoversMvSavesWhoseIndexEntryNamesAnotherTitleOrGlobalId() throws Exception {
        // The real index fixture carries an entry for slot 8 written under another game title.
        byte[] raw=mv("slot"),index=mv("index");
        Map<String,byte[]> files=new HashMap<>();
        files.put("www/save/global.rpgsave",index);
        files.put("www/save/file1.rpgsave",raw);
        files.put("www/save/file8.rpgsave",raw);
        var result=FolderSaves.scanMv("The Minimum Project","www/",files.keySet(),(path,limit)->files.get(path),1572,id->id==5);
        Set<Integer> ids=new TreeSet<>();for(int i=0;i<result.slots().length();i++)ids.add(result.slots().getJSONObject(i).getInt("id"));
        assertEquals(Set.of(1,8),ids);assertEquals(2,result.found());assertEquals(0,result.rejected());
        for(int i=0;i<result.slots().length();i++)
            assertEquals("The Minimum Project",result.slots().getJSONObject(i).getJSONObject("metadata").getString("title"));
    }
    @Test public void scanMZRootSavesAndRawZlibWithoutCrossPairing() throws Exception {
        JSONObject save=new JSONObject();
        for(String key:List.of("system","screen","timer","switches","variables","selfSwitches","actors","party","map","player"))save.put(key,new JSONObject());
        byte[] wrapped=mz(save.toString());byte[] raw=new String(wrapped,StandardCharsets.UTF_8).getBytes(StandardCharsets.ISO_8859_1);
        JSONObject meta=new JSONObject().put("title","MZ Example");
        Map<String,byte[]> data=new HashMap<>();
        data.put("saves/global.rmmzsave",mz(new JSONArray().put(0,meta).put(1,meta).toString()));
        data.put("saves/file0.rmmzsave",raw);data.put("www/save/file1.rmmzsave",raw);
        var result=FolderSaves.scan("MZ","MZ Example","www/",data.keySet(),(p,limit)->data.get(p));
        assertEquals(2,result.found());assertEquals(1,result.rejected());assertEquals(0,result.slots().getJSONObject(0).getInt("id"));
        assertArrayEquals(raw,Base64.getDecoder().decode(result.slots().getJSONObject(0).getString("zip")));
    }
}
