package pl.padport.app;

import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class CheatBackupStoreTest {
    private static final String ID="0123456789abcdef01234567",TITLE="Fixture";
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private static String payload(String engine,String local,String forage){
        return "{\"format\":\"PadPort saves\",\"version\":1,\"title\":\"Fixture\",\"engine\":\""+engine+"\",\"local\":"+local+",\"forage\":"+forage+"}";
    }
    @Test public void backupCopiesSlotsAndNeverTouchesOriginal() throws Exception{
        Path original=temp.getRoot().toPath().resolve("original.rpgsave");Files.writeString(original,"existing-slot");
        String mv=payload("MV","{\"RPG File1\":\"existing-slot\"}","{}");
        assertEquals("ok",CheatBackupStore.save(temp.getRoot(),ID,TITLE,"MV",mv));
        assertEquals("ok",CheatBackupStore.save(temp.getRoot(),ID,TITLE,"MV",mv));
        Path base=temp.getRoot().toPath().resolve("cheat-backups").resolve(ID);
        try(var f=Files.list(base)){
            var entries=f.toList();assertEquals(1,entries.size());assertEquals(mv,Files.readString(entries.get(0),StandardCharsets.UTF_8));
        }
        assertEquals("existing-slot",Files.readString(original));
        assertEquals(mv,CheatBackupStore.latest(temp.getRoot(),ID));
        assertNull(CheatBackupStore.latest(temp.getRoot(),"fedcba9876543210fedcba98"));
        String mz=payload("MZ","{}","{\"rmmzsave.53.file0\":\"actual-autosave\"}");
        assertEquals("ok",CheatBackupStore.save(temp.getRoot(),ID,TITLE,"MZ",mz));
        try(var f=Files.list(base)){assertEquals(2,f.count());}
    }
    @Test public void wrongTitleMissingSlotAndUnknownEnginesAreNotBackedUp(){
        assertEquals("no-slots",CheatBackupStore.save(temp.getRoot(),ID,TITLE,"MZ",payload("MZ","{}","{\"rmmzsave.53.config\":\"settings\"}")));
        assertEquals("invalid",CheatBackupStore.save(temp.getRoot(),ID,"Not Fixture","MV",payload("MV","{\"RPG File1\":\"saved\"}","{}")));
        assertEquals("invalid",CheatBackupStore.save(temp.getRoot(),"../unsafe",TITLE,"MV",payload("MV","{\"RPG File1\":\"saved\"}","{}")));
        assertEquals("invalid",CheatBackupStore.save(temp.getRoot(),ID,TITLE,"VX",payload("VX","{}","{}")));
        assertFalse(temp.getRoot().toPath().resolve("cheat-backups").toFile().exists());
    }
    @Test public void stopsAtQuotaWithoutDeletingPriorBackups() throws Exception{
        for(int i=0;i<8;i++)assertEquals("ok",CheatBackupStore.save(temp.getRoot(),ID,TITLE,"MV",payload("MV","{\"RPG File1\":\"slot-"+i+"\"}","{}")));
        assertEquals("limit",CheatBackupStore.save(temp.getRoot(),ID,TITLE,"MV",payload("MV","{\"RPG File1\":\"slot-other\"}","{}")));
        try(var f=Files.list(temp.getRoot().toPath().resolve("cheat-backups").resolve(ID))){assertEquals(8,f.count());}
    }
}
