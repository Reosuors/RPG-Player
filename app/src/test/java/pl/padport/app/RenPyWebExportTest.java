package pl.padport.app;

import org.junit.Test;
import java.util.Set;
import static org.junit.Assert.*;

public final class RenPyWebExportTest {
    private static final Set<String> STOCK=Set.of("index.html","renpy-pre.js","renpy.js","renpy.wasm","renpy.data","game.zip");
    private static final String HTML="<html><head><title>The Question</title><script src=\"renpy-pre.js\"></script></head><body><canvas id=\"canvas\"></canvas><script>window.gameZipURL = \"game.zip\";</script><script src=\"renpy.js\"></script></body></html>";
    @Test public void matchesStockEntryOnlyInACompleteExport(){
        assertTrue(RenPyWebExport.hasFiles(STOCK::contains));
        for(String missing:STOCK)assertFalse(RenPyWebExport.hasFiles(path->!missing.equals(path)&&STOCK.contains(path)));
        assertEquals("The Question",RenPyWebExport.title(HTML));
        assertNull(RenPyWebExport.title(HTML.replace("game.zip","https://other.invalid/game.zip")));
        assertNull(RenPyWebExport.title(HTML.replace("id=\"canvas\"","id=\"other\"")));
        assertNull(RenPyWebExport.title(HTML.replace("renpy-pre.js","other.js")));
        assertFalse(RenPyWebExport.hasFiles(Set.of("TheQuestion.exe","game/script.rpa","renpy/__init__.py")::contains));
        assertFalse(RenPyWebExport.hasFiles(Set.of("TheQuestion.apk","classes.dex","AndroidManifest.xml")::contains));
    }
    @Test public void probesExpectedFileHeaders(){
        assertTrue(RenPyWebExport.wasm(new byte[]{0,'a','s','m'}));
        assertFalse(RenPyWebExport.wasm(new byte[]{'P','K',3,4}));
        assertFalse(RenPyWebExport.wasm(new byte[]{0,'a','s'}));
        assertTrue(RenPyWebExport.zip(new byte[]{'P','K',3,4}));
        assertFalse(RenPyWebExport.zip(new byte[]{'P','K',5,6}));
        assertFalse(RenPyWebExport.zip(new byte[]{'P','K'}));
    }
    @Test public void allowsWebRuntimeAndProgressiveAssetsWithoutNativeCode(){
        for(String path:Set.of("renpy-pre.js","renpy.js","renpy.wasm","renpy.data","game.zip","game/images/bg club.jpg","game/theme.opus","game/theme.OPUS"))assertTrue(path,RenPyWebExport.assetPath(path));
        for(String path:Set.of("index.html","other.zip","nested/game.zip","game.rpa","game/script.rpyc","launch.exe","launch.apk","game/../root.apk"))assertFalse(path,RenPyWebExport.assetPath(path));
    }
}
