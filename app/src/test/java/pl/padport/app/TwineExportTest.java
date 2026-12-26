package pl.padport.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class TwineExportTest {
    private static String export(String format,String version,String start) {
        return "<!doctype html><head><title>A &amp; B</title><meta name=\"application-name\" content=\"SugarCube\" /></head>"
            +"<body><tw-storydata name=\"A &amp; B\" format=\""+format+"\" startnode=\""+start+"\" format-version=\""+version+"\" hidden></tw-storydata></body>";
    }
    @Test public void detectsSupportedExport() {assertEquals("A &amp; B",TwineExport.title(export("SugarCube","2.37.3","1")));}
    @Test public void refusesDifferentStoryFormatsOrGenericHtml() {
        assertNull(TwineExport.title(export("Harlowe","3.3.9","1")));
        assertNull(TwineExport.title(export("SugarCube","2.36.1","1")));
        assertNull(TwineExport.title(export("SugarCube","2.37.3","0")));
        assertNull(TwineExport.title("<title>Index</title><script src='tyrano.js'></script>"));
        assertNull(TwineExport.title(export("SugarCube","2.37.3","1").replace(" format=", " data-format=")));
    }
    @Test public void selectsRootHtmlAndOnlyExpectedAssetKinds() {
        assertTrue(TwineExport.filename("Stories of the Sea.HTML"));assertFalse(TwineExport.filename("nested/index.html"));
        assertFalse(TwineExport.filename("nested\\index.html"));assertFalse(TwineExport.filename("Story.rpa"));
        assertTrue(TwineExport.assetPath("images/art.WEBP"));assertTrue(TwineExport.assetPath("sound/chime.mp3"));
        assertFalse(TwineExport.assetPath("another-story.html"));assertFalse(TwineExport.assetPath("notes.txt"));
    }
}
