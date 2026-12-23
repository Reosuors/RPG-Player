package pl.padport.app;
import java.io.File;
import java.util.Arrays;
public class MarianNativeSmoke {
 public static void main(String[] args)throws Exception{
  var m=new File(args[0]);long t=System.nanoTime();
  try(var infer=new MarianInference(new File(m,"tokenizer.json"),new File(m,"onnx/encoder_model_quantized.onnx"),new File(m,"onnx/decoder_model_merged_quantized.onnx"),1)){
   System.out.printf("Startup %d ms%n",(System.nanoTime()-t)/1000000);
   String[] probes={"We should leave before sunrise."," The  silver lantern.","The💫guard","Save your progress before entering the cave."};
   long[][] known={{161,123,1522,504,56559,2,0},{31,25893,5289,6562,20064,2,0},{31,1,42250,0},{20416,147,668,504,11615,3,30027,2,0}};
   for(int i=0;i<probes.length;i++){
     long[] got=infer.tokenize(probes[i],false);
     System.out.println("TOKENS "+Arrays.toString(got));
     if(!Arrays.equals(known[i],got))throw new AssertionError("Tokenizer differs for test "+i);
   }
   for(String s:new String[]{"Good morning.","We should leave before sunrise.","The guard has the key.","You found a silver lantern.","Save your progress before entering the cave."}){
    long now=System.nanoTime();String arabic=infer.translate(s,()->false);System.out.printf("%d ms: %s%n",(System.nanoTime()-now)/1000000,arabic);
    if(!arabic.matches(".*[\\p{IsArabic}].*"))throw new AssertionError("No Arabic output");
   }
   if(!infer.translate("The guard has the key.",()->true).isEmpty())throw new AssertionError("Cancellation ignored");
  }
 }
}
