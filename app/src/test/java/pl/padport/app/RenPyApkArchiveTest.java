package pl.padport.app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class RenPyApkArchiveTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private static final String DATA="assets/x-game/";
    private static byte[] fixture(Map<String,String> files)throws IOException {
        var b=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(b)){
            for(var entry:files.entrySet()){
                var z=new ZipEntry(entry.getKey());z.setTime(0);zip.putNextEntry(z);
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));zip.closeEntry();
            }
        }
        return b.toByteArray();
    }
    private static Map<String,String> files(){
        var files=new LinkedHashMap<String,String>();files.put("AndroidManifest.xml","package marker");
        files.put("assets/private.mp3","host runtime, never read");files.put("classes.dex","never read");
        files.put(DATA+"x-script_version.txt","(8, 5, 3)");files.put(DATA+"x-script.rpyc","story script");
        files.put(DATA+"x-native.so","never read");return files;
    }
    @Test public void matchesPinnedVersionAndReopensSameIdentityWithoutExposingAndroidFiles()throws Exception {
        Path cache=temporary.getRoot().toPath();byte[] raw=fixture(files());String identity;
        try(var apk=RenPyApkArchive.copy(new ByteArrayInputStream(raw),cache)){
            identity=apk.fingerprint;
            assertEquals(RenPyContentImport.TrustedRuntime.RENPY_8_5_3,apk.runtime());
            var plan=RenPyContentImport.inspect(apk,RenPyContentImport.Layout.ANDROID_ASSETS,apk.runtime());
            assertEquals(2,plan.game().size());
            for(String excluded:new String[]{"classes.dex","assets/private.mp3",DATA+"x-native.so"})assertThrows(IOException.class,()->apk.open(excluded));
        }
        try(var again=RenPyApkArchive.copy(new ByteArrayInputStream(raw),cache)){assertEquals(identity,again.fingerprint);}
        var altered=files();altered.put(DATA+"x-script.rpyc","different script");
        try(var other=RenPyApkArchive.copy(new ByteArrayInputStream(fixture(altered)),cache)){assertNotEquals(identity,other.fingerprint);}
        assertEquals(0,temporary.getRoot().list().length);
    }
    @Test public void rejectsUnsupportedVersionAndIncompleteArchiveAndCleansUp()throws Exception {
        Path cache=temporary.getRoot().toPath();var files=files();files.put(DATA+"x-script_version.txt","(8, 5, 2)");
        try(var apk=RenPyApkArchive.copy(new ByteArrayInputStream(fixture(files)),cache)){assertThrows(IOException.class,apk::runtime);}
        byte[] full=fixture(files);byte[] partial=java.util.Arrays.copyOf(full,full.length-1);
        assertThrows(IOException.class,()->RenPyApkArchive.copy(new ByteArrayInputStream(partial),cache));
        files.remove("AndroidManifest.xml");
        assertThrows(IOException.class,()->RenPyApkArchive.copy(new ByteArrayInputStream(fixture(files)),cache));
        assertEquals(0,temporary.getRoot().list().length);
    }
    @Test public void userKeyboardDataIsEncodedOnlyAsUnicodeNumbers(){
        var command=RenPyApkTextInput.command("A'ب");
        assertNotNull(command);assertTrue(command.contains("65,39,1576"));assertFalse(command.contains("A'ب"));
        assertNull(RenPyApkTextInput.command("a\n"));assertNull(RenPyApkTextInput.command("a".repeat(65)));
    }
}
