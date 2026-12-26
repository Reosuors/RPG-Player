package pl.padport.app;

import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** One read-only synthetic origin per story. No direct bridge from imported JS to Java. */
final class StoryWebClient extends WebViewClient {
    // Exports include local scripts and styles. Remote networking, frames and workers are not needed.
    static final String CSP="default-src 'none'; script-src 'self' 'unsafe-inline' 'unsafe-eval'; style-src 'self' 'unsafe-inline'; "
        +"img-src 'self' data: blob:; media-src 'self' data: blob:; font-src 'self' data:; connect-src 'self'; "
        +"base-uri 'none'; form-action 'none'; frame-ancestors 'none'; frame-src 'none'; object-src 'none'; worker-src 'none'";
    final GameSource story;
    final String host, entry;
    final boolean renpy;
    final RenPyDesktopRunner desktop;
    Runnable start=()->{}, ready=()->{}, failed=()->{};
    StoryWebClient(GameSource story,RenPyDesktopRunner desktop){
        this.story=story;this.desktop=desktop;renpy=story.isRenPy();
        if(story.usesTrustedRunner()!=(desktop!=null))throw new IllegalArgumentException("Missing trusted runner");
        host=(story.isRenPyApk()?"ra":desktop!=null?"rd":renpy?"rp":"vn")+story.id+".padport.invalid";
        entry="https://"+host+"/"+Uri.encode(story.webEntry);
    }
    private boolean owns(Uri uri){return "https".equals(uri.getScheme())&&host.equals(uri.getHost())&&uri.getPort()==-1&&uri.getUserInfo()==null;}
    @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){return !request.isForMainFrame()||!entry.equals(request.getUrl().toString());}
    @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap icon){if(entry.equals(url))start.run();}
    @Override public void onPageFinished(WebView view,String url){if(entry.equals(url))ready.run();}
    @Override public boolean onRenderProcessGone(WebView view,android.webkit.RenderProcessGoneDetail detail){failed.run();return true;}
    @Override public void onReceivedHttpError(WebView view,WebResourceRequest request,WebResourceResponse response){if(request.isForMainFrame())failed.run();}
    @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
        Uri uri=request.getUrl();if(!owns(uri)||!"GET".equals(request.getMethod()))return error(403,"Blocked");
        try{
            String path=AssetPaths.normalize(uri.getPath());
            if(desktop!=null)return desktopRequest(request,path);
            if(request.isForMainFrame()){
                if(!story.webEntry.equals(path))return error(403,"Blocked");
                String html=new String(story.read(path,renpy?RenPyWebExport.HTML_LIMIT:TwineExport.HTML_LIMIT),StandardCharsets.UTF_8);
                if((renpy?RenPyWebExport.title(html):TwineExport.title(html.substring(0,Math.min(TwineExport.PROBE_LIMIT,html.length()))))==null)return error(422,"Unsupported story");
                return response("text/html",200,"OK",new ByteArrayInputStream(GameWebClient.inject(html).getBytes(StandardCharsets.UTF_8)),true,Map.of());
            }
            if("__padport__/bridge.js".equals(path))return response("application/javascript",200,"OK",story.context.getAssets().open(renpy?"renpy-web-vn.js":"twine-vn.js"),false,Map.of());
            if(!(renpy?RenPyWebExport.assetPath(path):TwineExport.assetPath(path)))return error(404,"Not found");
            GameSource.Entry asset=story.entry(path);if(asset==null)return error(404,"Not found");
            String range=null;for(var pair:request.getRequestHeaders().entrySet())if(pair.getKey().equalsIgnoreCase("Range"))range=pair.getValue();
            if(renpy&&"game.zip".equals(path)&&asset.size()>RenPyWebExport.ZIP_LIMIT)return error(413,"Game too large");
            String mime=renpy&&path.toLowerCase(java.util.Locale.ROOT).endsWith(".opus")?"audio/ogg":GameWebClient.mime(path);
            if(range==null||asset.size()<0)return response(mime,200,"OK",renpy&&"game.zip".equals(path)&&asset.size()<0?
                new Bounded(story.open(path),RenPyWebExport.ZIP_LIMIT):story.open(path),false,asset.size()>=0?
                Map.of("Accept-Ranges","bytes","Content-Length",Long.toString(asset.size())):Map.of());
            long[] span=AssetPaths.range(range,asset.size());
            if(span==null)return response("text/plain",416,"Range Not Satisfiable",new ByteArrayInputStream(new byte[0]),false,Map.of("Content-Range","bytes */"+asset.size()));
            InputStream full=story.open(path);
            try{
                long left=span[0];while(left>0){long n=full.skip(left);if(n==0){if(full.read()==-1)throw new IOException("Short read");n=1;}left-=n;}
                long length=span[1]-span[0]+1;
                return response(mime,206,"Partial Content",new Bounded(full,length),false,Map.of("Accept-Ranges","bytes","Content-Length",Long.toString(length),
                    "Content-Range","bytes "+span[0]+"-"+span[1]+"/"+asset.size()));
            }catch(IOException e){full.close();throw e;}
        }catch(IllegalArgumentException e){return error(403,"Blocked");}
        catch(IOException|SecurityException e){return error(404,"Not found");}
    }
    private WebResourceResponse desktopRequest(WebResourceRequest request,String path)throws IOException{
        if(request.isForMainFrame()){
            if(!entry.equals(request.getUrl().toString())||!"index.html".equals(path))return error(403,"Blocked");
            try(InputStream in=desktop.open(path)){
                String html=new String(GameSource.readBounded(in,RenPyWebExport.HTML_LIMIT),StandardCharsets.UTF_8);
                if(RenPyWebExport.title(html)==null)return error(422,"Unsupported runner");
                return response("text/html",200,"OK",new ByteArrayInputStream(GameWebClient.inject(html).getBytes(StandardCharsets.UTF_8)),true,Map.of());
            }
        }
        if("__padport__/bridge.js".equals(path))return response("application/javascript",200,"OK",story.context.getAssets().open("renpy-web-vn.js"),false,Map.of());
        if("index.html".equals(path))return error(403,"Blocked");
        long size=desktop.size(path);if(size<0)return error(404,"Not found");
        String range=null;
        for(var header:request.getRequestHeaders().entrySet())if(header.getKey().equalsIgnoreCase("Range"))range=header.getValue();
        String mime=GameWebClient.mime(path);
        if(range==null)return response(mime,200,"OK",desktop.open(path),false,Map.of("Accept-Ranges","bytes","Content-Length",Long.toString(size)));
        long[] span=AssetPaths.range(range,size);
        if(span==null)return response("text/plain",416,"Range Not Satisfiable",new ByteArrayInputStream(new byte[0]),false,Map.of("Content-Range","bytes */"+size));
        InputStream in=desktop.open(path);
        try{
            long remaining=span[0];while(remaining>0){long n=in.skip(remaining);if(n==0){if(in.read()==-1)throw new IOException("Short read");n=1;}remaining-=n;}
            long count=span[1]-span[0]+1;
            return response(mime,206,"Partial Content",new Bounded(in,count),false,Map.of("Accept-Ranges","bytes","Content-Length",Long.toString(count),"Content-Range","bytes "+span[0]+"-"+span[1]+"/"+size));
        }catch(IOException e){in.close();throw e;}
    }
    private static WebResourceResponse error(int code,String message){
        return response("text/plain",code,message,new ByteArrayInputStream(message.getBytes(StandardCharsets.UTF_8)),true,Map.of());
    }
    private static WebResourceResponse response(String mime,int status,String label,InputStream data,boolean document,Map<String,String> extra){
        var headers=new HashMap<>(extra);headers.put("Cache-Control","no-store");headers.put("X-Content-Type-Options","nosniff");
        if(document)headers.put("Content-Security-Policy",CSP);
        return new WebResourceResponse(mime,mime.startsWith("text/")||mime.contains("javascript")||mime.contains("json")?"UTF-8":null,status,label,headers,data);
    }
    private static final class Bounded extends FilterInputStream {
        long left;
        Bounded(InputStream full,long length){super(full);left=length;}
        @Override public int read() throws IOException{if(left<=0)return -1;int x=in.read();if(x>=0)left--;return x;}
        @Override public int read(byte[] b,int offset,int count)throws IOException{if(count==0)return 0;if(left<=0)return -1;int n=in.read(b,offset,(int)Math.min(count,left));if(n>0)left-=n;return n;}
    }
}
