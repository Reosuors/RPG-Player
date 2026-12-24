package pl.padport.app;
import org.junit.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import static org.junit.Assert.*;
import static pl.padport.app.NativeFolderSaves.Engine.*;

public class NativeFolderSavesTest {
    private static void sym(ByteArrayOutputStream out,String name){out.write(':');out.write(name.length()+5);out.writeBytes(name.getBytes(StandardCharsets.US_ASCII));}
    private static void obj(ByteArrayOutputStream out,String name){out.write('o');sym(out,name);out.write(0);}
    private static void dump(ByteArrayOutputStream out,int... bytes){out.write(4);out.write(8);for(int n:bytes)out.write(n);}
    private static void objDump(ByteArrayOutputStream out,String name){dump(out);obj(out,name);}
    static byte[] rgss(NativeFolderSaves.Engine type){
        var o=new ByteArrayOutputStream();
        if(type==ACE){
            dump(o,'{',0);dump(o,'{',10);
            String[] k={"system","party","map","player","actors"}, v={"Game_System","Game_Party","Game_Map","Game_Player","Game_Actors"};
            for(int i=0;i<k.length;i++){sym(o,k[i]);obj(o,v[i]);}
        }else{
            dump(o,'[',0);dump(o,'i',12);if(type==VX){objDump(o,"RPG::BGM");objDump(o,"RPG::BGS");}
            objDump(o,"Game_System");if(type==VX)objDump(o,"Game_Message");
            for(String c:List.of("Game_Switches","Game_Variables","Game_SelfSwitches")) objDump(o,c);
            if(type==XP)objDump(o,"Game_Screen");
            for(String c:List.of("Game_Actors","Game_Party","Game_Troop","Game_Map","Game_Player"))objDump(o,c);
        }
        return o.toByteArray();
    }
    @Test public void checksStockRgssShapeAndRejectsTruncationAndCrossEngine(){
        for(var type:List.of(XP,VX,ACE)){
            byte[] raw=rgss(type);
            for(var other:List.of(XP,VX,ACE,CLASSIC))assertEquals(type==other,NativeFolderSaves.valid(other,raw,id->true));
            assertFalse(NativeFolderSaves.valid(type,Arrays.copyOf(raw,raw.length-1),id->true));
            for(int i=0;i<raw.length;i++)assertFalse(NativeFolderSaves.valid(type,Arrays.copyOf(raw,i),id->true));
        }
    }
    @Test public void lcfHeaderAloneIsNotEnoughAndMapMustExist(){
        var raw=new ByteArrayOutputStream();raw.write(11);raw.writeBytes("LcfSaveData".getBytes(StandardCharsets.US_ASCII));
        assertFalse(NativeFolderSaves.valid(CLASSIC,raw.toByteArray(),id->true));
        for(int n:new int[]{0x65,1,0,0x68,4,0x0b,1,3,0,0})raw.write(n);
        assertTrue(NativeFolderSaves.valid(CLASSIC,raw.toByteArray(),id->id==3));
        assertFalse(NativeFolderSaves.valid(CLASSIC,raw.toByteArray(),id->id==2));
    }
    @Test public void usesStandardNamesAndAtomicNoReplaceEvenWithDifferentCasePresent() throws Exception {
        assertEquals("Save1.rxdata",XP.filename(1));assertEquals("Save1.rvdata",VX.filename(1));
        assertEquals("Save01.rvdata2",ACE.filename(1));assertEquals("Save01.lsd",CLASSIC.filename(1));
        assertEquals(1,NativeFolderSaves.slot(ACE,".Save/sAvE01.RvDaTa2"));
        assertEquals(0,NativeFolderSaves.slot(ACE,"Data/Save01.rvdata2"));
        var dir=Files.createTempDirectory("rpg-native-save");
        try{
            assertFalse(NativeFolderSaves.occupied(ACE,1,dir.toFile()));
            assertTrue(NativeFolderSaves.install(dir.toFile(),"Save01.rvdata2",new byte[]{4,8}));
            assertFalse(NativeFolderSaves.install(dir.toFile(),"Save01.rvdata2",new byte[]{1}));
            assertArrayEquals(new byte[]{4,8},Files.readAllBytes(dir.resolve("Save01.rvdata2")));
            Files.write(dir.resolve("sAvE02.RvDaTa2.BAK"),new byte[]{3});
            assertTrue(NativeFolderSaves.occupied(ACE,2,dir.toFile()));
            assertEquals(2,dir.toFile().list().length);
        }finally{for(File f:dir.toFile().listFiles())f.delete();Files.delete(dir);}
    }
    @Test public void manualCommitDoesNotOverwriteSlotsOrBackupFiles() throws Exception {
        var dest=Files.createTempDirectory("native-picked-slots");
        try{
            Files.write(dest.resolve("Save01.lsd.bak"),new byte[]{1});
            Files.write(dest.resolve("Save02.lsd"),new byte[]{2});
            var batch=new NativeFolderSaves.Manual(Map.of(1,new byte[]{7},2,new byte[]{8},3,new byte[]{9}),3);
            var result=NativeFolderSaves.commit(CLASSIC,batch,dest.toFile(),dest.toFile());
            assertEquals(1,result.added());assertEquals(2,result.skipped());
            assertFalse(Files.exists(dest.resolve("Save01.lsd")));
            assertArrayEquals(new byte[]{2},Files.readAllBytes(dest.resolve("Save02.lsd")));
            assertArrayEquals(new byte[]{9},Files.readAllBytes(dest.resolve("Save03.lsd")));
        }finally{for(File f:dest.toFile().listFiles())f.delete();Files.delete(dest);}
    }
}
