package pl.padport.app;

import java.nio.file.Files;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class DialogueCacheTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    @Test public void reloadReusesExactTextAndDisplayWithoutPreparingAgain() throws Exception {
        var root=temp.newFolder();var file=new java.io.File(root,"game.json");
        var prior=new DialogueCache.Store(file);prior.load();
        assertFalse(prior.prepared());
        prior.put("Go to the castle", "اذهب إلى القلعة");
        prior.label("Leave", "غادر");
        prior.put("Untranslated", "English");
        prior.complete();prior.flush();
        var fresh=new DialogueCache.Store(file);fresh.load();
        assertTrue(fresh.prepared());assertEquals("اذهب إلى القلعة",fresh.get("Go to the castle"));
        assertEquals("غادر",fresh.labels().get("Leave"));
        assertNull(fresh.get("Go to the harbor"));assertNull(fresh.get("Untranslated"));
        var other=new DialogueCache.Store(new java.io.File(root,"other.json"));other.load();
        assertFalse(other.prepared());assertNull(other.get("Go to the castle"));
    }
    @Test public void reopeningMigratesHashedLegacyWithoutRescanAndKeepsNewResults() throws Exception {
        var f=temp.newFile();
        Files.writeString(f.toPath(),new JSONObject().put(DialogueBatch.key("First"),"أول").toString());
        var cache=new DialogueCache.Store(f);cache.load();
        assertTrue(cache.prepared());assertEquals("أول",cache.get("First"));
        cache.put("Second","ثاني");cache.flush();
        var fresh=new DialogueCache.Store(f);fresh.load();
        assertEquals("أول",fresh.get("First"));assertEquals("ثاني",fresh.get("Second"));assertTrue(fresh.prepared());
    }
    @Test public void explicitSkipSurvivesWithoutQuotesAndCorruptCacheIsSafe() throws Exception {
        var f=temp.newFile();Files.writeString(f.toPath(),"{");
        var skipped=new DialogueCache.Store(f);skipped.load();assertFalse(skipped.prepared());
        skipped.complete();skipped.flush();
        var fresh=new DialogueCache.Store(f);fresh.load();assertTrue(fresh.prepared());assertFalse(fresh.hasWords());
    }
}
