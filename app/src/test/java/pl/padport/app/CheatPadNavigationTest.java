package pl.padport.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class CheatPadNavigationTest {
    @Test public void analogAndDpadAdvanceOnceUntilRelease(){
        var pad=new CheatPadNavigation();
        assertEquals("right",pad.update(.65f,0,false,false,false,false,false,false));
        assertNull(pad.update(.91f,0,false,false,false,true,false,false));
        assertNull(pad.update(0,0,false,false,false,false,false,false));
        assertEquals("right",pad.update(0,0,false,false,false,true,false,false));
    }
    @Test public void backWinsOverConfirmAndNextSessionClearsHeldKeys(){
        var pad=new CheatPadNavigation();
        assertEquals("back",pad.update(0,0,false,false,false,false,true,true));
        assertNull(pad.update(0,0,false,false,false,false,true,false));
        pad.reset();
        assertEquals("ok",pad.update(0,0,false,false,false,false,true,false));
    }
    @Test public void centerDriftDoesNotNavigate(){
        assertNull(new CheatPadNavigation().update(.18f,-.14f,false,false,false,false,false,false));
    }
}
