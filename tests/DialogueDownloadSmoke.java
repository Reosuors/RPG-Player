package pl.padport.app;

import java.io.*;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.Certificate;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;

/** Run with the pinned six local model files; no network, game, or user data. */
public final class DialogueDownloadSmoke {
    private static final String ENCODER="onnx/encoder_model_quantized.onnx";
    private static final String DECODER="onnx/decoder_model_merged_quantized.onnx";
    private static final List<String> PARTS=List.of("config.json","generation_config.json","tokenizer.json","tokenizer_config.json",ENCODER,DECODER);
    static final class Fixture extends HttpsURLConnection {
        private final String name;
        private final Path models;
        private final boolean redirect, failOnce, ignoreRange, offline;
        private final List<String> log;
        Fixture(URL url,Path models,List<String> log,boolean flaky,boolean offline){
            super(url);this.models=models;this.log=log;this.offline=offline;
            redirect=url.getHost().equals("huggingface.co");name=url.getPath().substring(url.getPath().indexOf(DialogueModelPack.REV)+DialogueModelPack.REV.length()+1);
            failOnce=flaky&&name.equals(ENCODER);ignoreRange=name.equals(DECODER);
        }
        long offset(){String range=getRequestProperty("Range");return range==null?0:Long.parseLong(range.substring(6,range.length()-1));}
        @Override public int getResponseCode(){return offline?503:redirect?302:offset()>0&&name.equals("tokenizer.json")?416:offset()>0&&!ignoreRange?206:200;}
        @Override public String getHeaderField(String key){
            if(redirect&&key.equals("Location"))return "https://us.aws.cdn.hf.co"+url.getPath();
            if(!key.equals("Content-Range")||getResponseCode()!=206)return null;
            long size=models.resolve(name).toFile().length();return "bytes "+offset()+"-"+(size-1)+"/"+size;
        }
        @Override public InputStream getInputStream() throws IOException {
            long offset=offset();log.add(name+":"+offset+":"+getResponseCode());
            InputStream source=Files.newInputStream(models.resolve(name));
            if(!ignoreRange)source.skipNBytes(offset);
            if(!failOnce||offset>0)return source;
            return new FilterInputStream(source){int budget=70000;
                @Override public int read(byte[] b,int at,int count) throws IOException{
                    if(budget<=0)throw new java.net.SocketTimeoutException("fixture: cut connection");
                    int n=super.read(b,at,Math.min(budget,count));budget-=n;return n;
                }
            };
        }
        @Override public void disconnect(){} @Override public boolean usingProxy(){return false;} @Override public void connect(){}
        @Override public String getCipherSuite(){return "fixture";} @Override public Certificate[] getLocalCertificates(){return null;}
        @Override public Certificate[] getServerCertificates(){return null;}
    }
    static void expect(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        Path models=Path.of(args[0]);Path temp=Files.createTempDirectory("rpg-model-qa-");
        try {
            List<String> requests=new ArrayList<>();
            Path output=temp.resolve("data");Files.createDirectories(output.resolve("onnx"));
            Files.write(output.resolve(DECODER+".partial"),new byte[13000]);
            Files.write(output.resolve("tokenizer.json.partial"),new byte[500]);
            Files.write(output.resolve("config.json.partial"),new byte[1311]); // complete but corrupt; must replace and verify
            DialogueModelPack pack=new DialogueModelPack(output.toFile(),url->new Fixture(url,models,requests,true,false));
            DialogueWorkGate gate=new DialogueWorkGate();
            List<Long> progress=new ArrayList<>();
            long[] atPlay={-1};
            gate.download(pack,()->false,bytes->{
                progress.add(bytes);
                if(atPlay[0]<0&&bytes>100000){gate.gameVisible(true);atPlay[0]=bytes;}
            });
            expect(atPlay[0]>0&&atPlay[0]<DialogueModelPack.SIZE&&gate.pausePreparation(),"game started while model download was incomplete");
            expect(progress.get(progress.size()-1)>atPlay[0],"the real installer kept downloading while library inference was gated");
            gate.gameVisible(false);expect(!gate.pausePreparation(),"library inference can resume after leaving gameplay");
            expect(pack.ready()&&pack.remaining()==0&&progress.get(progress.size()-1)==DialogueModelPack.SIZE,"completion");
            expect(requests.stream().anyMatch(x->x.startsWith(ENCODER+":")&&x.endsWith(":206")&&!x.contains(":0:")),"resume after interruption: "+requests);
            expect(requests.contains(DECODER+":13000:200"),"full-response fallback: "+requests);
            expect(requests.contains("tokenizer.json:0:200"),"416 full-response fallback");
            expect(requests.contains("config.json:0:200"),"recovered from corrupt complete partial");
            for(String name:PARTS){expect(Files.mismatch(output.resolve(name),models.resolve(name))==-1,"hash and bytes: "+name);expect(!Files.exists(output.resolve(name+".partial")),"partial cleanup");}
            pack.install(()->false,b->expect(b==DialogueModelPack.SIZE,"already ready"));
            expect(DialogueModelPack.allowed(new URL("https://us.aws.cdn.hf.co/file")),"current CDN");
            for(String url:List.of("https://cdn.hf.co.example.com/a","http://us.aws.cdn.hf.co/a","https://user@us.aws.cdn.hf.co/a","https://us.aws.cdn.hf.co:444/a"))expect(!DialogueModelPack.allowed(new URL(url)),"denied unsafe URL");
            expect(!DialogueModelPack.validRange("bytes 5-8/20",5,20),"reject bad range");
            DialogueModelPack fail=new DialogueModelPack(temp.resolve("bad").toFile(),url->new Fixture(url,models,new ArrayList<>(),false,true));
            try{fail.install(()->false,b->{});throw new AssertionError("expected server error");}catch(DialogueModelPack.DownloadFailure ex){expect(ex.problem==DialogueModelPack.Problem.SERVER,"server reason");}
            DialogueModelPack full=new DialogueModelPack(temp.resolve("nonexistent/data").toFile(),url->{throw new AssertionError("no network when storage preflight fails");});
            try{full.install(()->false,b->{});throw new AssertionError("expected storage error");}catch(DialogueModelPack.DownloadFailure ex){expect(ex.problem==DialogueModelPack.Problem.STORAGE,"storage reason");}
            System.out.println("PASS: CDN, range resume, 200 restart, hash recovery, all six byte comparisons, download through gameplay, barriers and error types");
        } finally {try(var walk=Files.walk(temp)){for(Path path:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);}}
    }
}
