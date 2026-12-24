package pl.padport.app;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.IOException;
import java.util.*;

public class GameCollectionTest {
    private static GameCollection.Child dir(String id,String name){return new GameCollection.Child(id,name,true,-1);}
    private static GameCollection.Child file(String id,String name){return new GameCollection.Child(id,name,false,10);}
    private static class Tree implements GameCollection.Tree {
        final Map<String,List<GameCollection.Child>> dirs=new HashMap<>();
        final Map<String,String> engines=new HashMap<>();final Set<String> scanned=new LinkedHashSet<>();
        public List<GameCollection.Child> list(String id) throws IOException {
            assertTrue("Each folder should only be walked once",scanned.add(id));
            if(id.equals("denied"))throw new IOException("Unreadable");
            return dirs.getOrDefault(id,List.of());
        }
        public GameCollection.Hit identify(String id,String label,List<GameCollection.Child> children){
            if(!engines.containsKey(id))return null;
            String alias=id.equals("mv")?"child-www":"";
            return new GameCollection.Hit(id,id,alias,"Fixture "+id,engines.get(id),label);
        }
    }
    @Test public void walksCollectionStopsAtGameRootsAndDoesNotTreatAssetsAsGames() throws Exception {
        Tree t=new Tree();t.dirs.put("root",List.of(dir("mz","C Game"),dir("shelf","B Group"),dir("mv","A Game"),dir("denied","D Folder"),file("zip","My archive.zip")));
        t.dirs.put("shelf",List.of(dir("legacy","Native"),dir("mv","Duplicate alias"),dir("root","Loop")));
        t.dirs.put("mv",List.of(dir("child-www","www"),dir("assets","images")));t.dirs.put("mz",List.of(dir("19","plugins")));
        t.engines.put("mv","MV");t.engines.put("mz","MZ");t.engines.put("legacy","VX Ace");t.engines.put("child-www","MV");
        var result=GameCollection.discover(t,"root");
        assertEquals(List.of("A Game","C Game","B Group / Native"),result.hits().stream().map(GameCollection.Hit::label).toList());
        assertEquals(List.of("MV","MZ","VX Ace"),result.hits().stream().map(GameCollection.Hit::engine).toList());
        assertFalse(t.scanned.contains("child-www"));assertFalse(t.scanned.contains("assets"));assertFalse(t.scanned.contains("19"));
        assertEquals(1,result.unreadable());assertFalse(result.limited());
        assertTrue(GameCollection.contains(Set.of("child-www"),result.hits().get(0)));assertFalse(GameCollection.contains(Set.of("mz"),result.hits().get(0)));
    }
    @Test public void directGameIsReturnedAloneAndDepthLimitIsReported() throws Exception {
        Tree t=new Tree();t.dirs.put("root",List.of(dir("sub","www")));t.engines.put("root","MZ");t.engines.put("sub","MZ");
        assertEquals(List.of("root"),GameCollection.discover(t,"root").hits().stream().map(GameCollection.Hit::document).toList());
        assertEquals(Set.of("root"),t.scanned);
        Tree deep=new Tree();for(int i=0;i<GameCollection.MAX_DEPTH+2;i++)deep.dirs.put(""+i,List.of(dir(""+(i+1),"Shelf")));
        assertTrue(GameCollection.discover(deep,"0").limited());assertEquals(GameCollection.MAX_DEPTH+1,deep.scanned.size());
    }
    @Test public void gameCountLimitDoesNotSilentlyPresentPartialScanAsComplete() throws Exception {
        Tree t=new Tree();var dirs=new ArrayList<GameCollection.Child>();
        for(int i=0;i<GameCollection.MAX_GAMES+2;i++){String id="g"+i;dirs.add(dir(id,id));t.engines.put(id,"2000/2003");}
        t.dirs.put("root",dirs);var result=GameCollection.discover(t,"root");
        assertEquals(GameCollection.MAX_GAMES,result.hits().size());assertTrue(result.limited());
    }
    @Test public void bulkLibraryCommitNeverReplacesExistingRecords() throws Exception {
        JSONObject saved=new JSONObject().put("id","a").put("lastPlayed",17).put("dualScreen",true).put("uri","direct");
        List<JSONObject> lib=new ArrayList<>(List.of(saved));
        JSONObject scan=new JSONObject().put("id","a").put("uri","parent");
        JSONObject added=new JSONObject().put("id","b").put("uri","parent").put("rootDocumentId","childB");
        assertEquals(1,Library.addNewRecords(lib,List.of(scan,added,added)));assertSame(saved,lib.get(0));assertSame(added,lib.get(1));
        assertEquals(0,Library.addNewRecords(lib,List.of(scan,added)));
    }
}
