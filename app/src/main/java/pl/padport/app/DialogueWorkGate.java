package pl.padport.app;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Game visibility gates CPU inference only. It never cancels the shared data download. */
final class DialogueWorkGate {
    private final AtomicInteger playing=new AtomicInteger();
    void gameVisible(boolean visible){
        if(visible)playing.incrementAndGet();
        else playing.updateAndGet(count->Math.max(0,count-1));
    }
    boolean pausePreparation(){return playing.get()>0;}
    void download(DialogueModelPack model,BooleanSupplier stop,LongConsumer progress) throws IOException {
        model.install(stop,progress);
    }
}
