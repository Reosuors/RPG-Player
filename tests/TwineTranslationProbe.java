package pl.padport.app;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
public class TwineTranslationProbe {
 public static void main(String[] args)throws Exception {
  var m=new File(args[0]);
  try(var model=new MarianInference(new File(m,"tokenizer.json"),new File(m,"onnx/encoder_model_quantized.onnx"),new File(m,"onnx/decoder_model_merged_quantized.onnx"),2);
      var in=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8))){
   System.out.println("READY");
   for(String s;(s=in.readLine())!=null;)System.out.println(JSONObject.quote(model.translate(s,()->false)));
  }
 }
}
