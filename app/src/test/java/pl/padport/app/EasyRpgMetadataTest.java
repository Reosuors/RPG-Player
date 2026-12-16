package pl.padport.app;

import org.json.JSONObject;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import static org.junit.Assert.*;

public class EasyRpgMetadataTest {
    private static byte[] header(String name) {
        byte[] bytes = new byte[name.length()+1];
        bytes[0]=(byte)name.length();
        System.arraycopy(name.getBytes(StandardCharsets.US_ASCII),0,bytes,1,name.length());
        return bytes;
    }
    @Test public void validatesLcfSignatureAndRejectsShortWrongOrMalformedFile() {
        assertTrue(GameSource.classicHeader(header("LcfDataBase"),"LcfDataBase"));
        assertTrue(GameSource.classicHeader(header("LcfMapTree"),"LcfMapTree"));
        assertFalse(GameSource.classicHeader(header("LcfDataBase"),"LcfMapTree"));
        byte[] bad=header("LcfDataBase"); bad[0]=0;
        assertFalse(GameSource.classicHeader(bad,"LcfDataBase"));
        assertFalse(GameSource.classicHeader(Arrays.copyOf(bad,5),"LcfDataBase"));
    }
    @Test public void classicIsSeparateFromWebAndRgss() {
        JSONObject classic=new JSONObject().put("engine",GameSource.CLASSIC);
        assertTrue(GameEngine.isClassicGame(classic));
        assertFalse(GameEngine.isWebGame(classic));
        assertEquals(org.easyrpg.player.player.EasyRpgPlayerActivity.class,GameEngine.player(null,classic));
        assertEquals(RgssActivity.class,GameEngine.player(null,new JSONObject().put("engine","XP").put("exec","Game")));
        assertTrue(GameEngine.isWebGame(new JSONObject().put("engine","MV")));
    }
}
