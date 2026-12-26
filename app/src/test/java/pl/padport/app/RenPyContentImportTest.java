package pl.padport.app;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

public final class RenPyContentImportTest {
    @Rule public final TemporaryFolder work=new TemporaryFolder();
    private static final RenPyContentImport.Layout DESKTOP=RenPyContentImport.Layout.DESKTOP;
    private static final RenPyContentImport.Layout APK=RenPyContentImport.Layout.ANDROID_ASSETS;
    private static final class Game implements RenPyContentImport.Source {
        final Map<String,byte[]> contents=new LinkedHashMap<>();
        final Map<String,Long> sizes=new LinkedHashMap<>();
        final List<String> read=new ArrayList<>();
        Game put(String name,String data){contents.put(name,data.getBytes(StandardCharsets.UTF_8));return this;}
        @Override public Collection<RenPyContentImport.Entry> entries(){
            var out=new ArrayList<RenPyContentImport.Entry>();
            contents.forEach((name,data)->out.add(new RenPyContentImport.Entry(name,sizes.getOrDefault(name,(long)data.length))));
            return out;
        }
        @Override public InputStream open(String name){read.add(name);return new ByteArrayInputStream(contents.get(name));}
    }
    private static Game desktop(){return new Game().put("Title.exe","never run").put("game/script_version.txt","(8, 6, 2)")
        .put("game/script.rpyc","compiled dialogue").put("game/art/café.png","image").put("game/art.rpa","ordinary archive")
        .put("renpy/vc_version.py","not imported").put("game/native.dll","not imported").put("game/cache/old.txt","not imported").put("game/saves/session.txt","not imported");}
    private static Game apk(){return new Game().put("assets/private.mp3","stock bootstrap, not imported").put("assets/x-game/x-script_version.txt","(8, 6, 2)")
        .put("assets/x-game/x-script.rpyc","compiled dialogue").put("assets/x-game/x-art/x-café.png","image").put("assets/x-game/x-art.rpa","ordinary archive")
        .put("classes.dex","never run").put("assets/x-game/x-native.so","never run").put("lib/arm64-v8a/libmain.so","never run");}
    private Path engine(boolean injectGame)throws Exception {
        Path p=work.newFile().toPath();try(var z=new ZipOutputStream(Files.newOutputStream(p))){
            for(String s:injectGame?new String[]{"main.py","renpy/bootstrap.pyc","game/alien.rpyc"}:new String[]{"main.py","renpy/bootstrap.pyc"}){
                z.putNextEntry(new ZipEntry(s));z.write(s.getBytes(StandardCharsets.US_ASCII));z.closeEntry();
            }
        }
        return p;
    }
    private static byte[] hash(Path file)throws Exception{return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));}
    @Test public void desktopAndStockApkMapOnlyBoundedGameMembers()throws Exception {
        for(var layout:List.of(DESKTOP,APK)){
            Game game=layout==DESKTOP?desktop():apk();var plan=RenPyContentImport.inspect(game,layout);
            assertEquals(4,plan.game().size());assertEquals(1,game.read.size());
            Path engine=engine(false),out=work.getRoot().toPath().resolve(layout+".zip");
            RenPyContentImport.stage(game,layout,engine,hash(engine),out);
            try(var z=new ZipFile(out.toFile())){
                assertEquals(7,z.size());assertNotNull(z.getEntry("main.py"));assertNotNull(z.getEntry("renpy/bootstrap.pyc"));
                for(var m:plan.game())try(var in=z.getInputStream(z.getEntry(m.target()))){assertArrayEquals(game.contents.get(m.original()),in.readAllBytes());}
            }
            assertTrue(game.read.stream().allMatch(x->layout==DESKTOP?x.startsWith("game/"):x.startsWith("assets/x-game/")));
        }
    }
    @Test public void selectsOnlyTheExplicitlyMatchingTrustedRuntime()throws Exception {
        var legacy=RenPyContentImport.TrustedRuntime.RENPY_8_5_3;
        Game matching=apk().put("assets/x-game/x-script_version.txt","(8, 5, 3)");
        Path runner=engine(false),out=work.getRoot().toPath().resolve("game.zip");
        byte[] pinned=hash(runner);
        assertThrows(IOException.class,()->RenPyContentImport.stage(matching,APK,runner,pinned,out));
        assertFalse(Files.exists(out));
        assertThrows(IOException.class,()->RenPyContentImport.inspect(apk(),APK,legacy));
        assertThrows(IOException.class,()->RenPyContentImport.inspect(apk().put("assets/x-game/x-script_version.txt","(8, 5, 2)"),APK,legacy));
        RenPyContentImport.stage(matching,APK,legacy,runner,pinned,out);
        try(var z=new ZipFile(out.toFile())){
            assertNotNull(z.getEntry("game/script.rpyc"));
            assertNull(z.getEntry("classes.dex"));
        }
    }
    @Test public void rejectsUnknownLegacyAndOversize()throws Exception {
        assertThrows(IOException.class,()->RenPyContentImport.inspect(desktop().put("game/script_version.txt","(7, 4, 11)"),DESKTOP));
        assertThrows(IOException.class,()->RenPyContentImport.inspect(apk().put("assets/x-game/x-script_version.txt","(8, 6, 1)"),APK));
        assertThrows(IOException.class,()->RenPyContentImport.inspect(new Game().put("Title.exe","alone"),DESKTOP));
        assertThrows(IOException.class,()->RenPyContentImport.inspect(new Game().put("classes.dex","generic"),APK));
        Game huge=desktop();huge.sizes.put("game/art.rpa",RenPyContentImport.GAME_LIMIT+1);
        assertThrows(IOException.class,()->RenPyContentImport.inspect(huge,DESKTOP));
    }
    @Test public void rejectsPathAliasesAndFolderShadows()throws Exception {
        assertThrows(IOException.class,()->RenPyContentImport.inspect(desktop().put("game/../script.rpyc","bad"),DESKTOP));
        assertThrows(IOException.class,()->RenPyContentImport.inspect(apk().put("assets/x-game/x-../x-script.rpyc","bad"),APK));
        assertThrows(IOException.class,()->RenPyContentImport.inspect(apk().put("assets/x-game/x-G:/x-script.rpyc","bad"),APK));
        assertThrows(IOException.class,()->RenPyContentImport.inspect(desktop().put("game/ART.rpa","dupe"),DESKTOP));
        assertThrows(IOException.class,()->RenPyContentImport.inspect(desktop().put("game/art.rpa/layer.png","shadow"),DESKTOP));
    }
    @Test public void rejectsUnprovenBootstrapsAndDoesNotPublishPartialOutput()throws Exception {
        Path clean=engine(false),injected=engine(true),out=work.getRoot().toPath().resolve("output.zip");
        assertThrows(IOException.class,()->RenPyContentImport.stage(desktop(),DESKTOP,clean,new byte[32],out));
        assertThrows(IOException.class,()->RenPyContentImport.stage(desktop(),DESKTOP,injected,hash(injected),out));
        Game changed=desktop();changed.sizes.put("game/art.rpa",1L);
        assertThrows(IOException.class,()->RenPyContentImport.stage(changed,DESKTOP,clean,hash(clean),out));
        assertFalse(Files.exists(out));
        assertEquals(2,work.getRoot().list().length);
    }
}
