package pl.padport.app;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

/** Small, private thumbnails. Source game files and selected pictures are read-only. */
final class ArtworkStore {
    private static final int MAX_BYTES=32*1024*1024,MAX_EDGE=1280;
    private static File file(Context context,String id,String suffix) {
        if(!id.matches("[0-9a-f]{24}"))throw new IllegalArgumentException("Invalid game identifier");
        File directory=new File(context.getFilesDir(),"artwork");
        if(!directory.isDirectory()&&!directory.mkdirs())throw new IllegalStateException(AppLanguage.text(context,R.string.thumbnail_directory_error));
        return new File(directory,id+suffix);
    }
    static Bitmap load(Context context,JSONObject game) throws Exception {
        String id=game.getString("id");
        Bitmap image=readCache(file(context,id,".custom.jpg"));
        if(image!=null)return image;
        image=readCache(file(context,id,".auto.jpg"));
        if(image!=null&&!blank(image))return image;
        if(image!=null){image.recycle();Files.deleteIfExists(file(context,id,".auto.jpg").toPath());}
        if(file(context,id,".none").exists())return null;
        GameSource source=GameSource.restore(context,game);
        Bitmap cover=cover(source);
        if(cover!=null){save(context,file(context,id,".auto.jpg"),cover);return cover;}
        if(source.isClassic())return null; // LCF title artwork is not a web or RGSS asset.
        if(source.isRgss()){
            byte[] title=null;
            try{title=RgssArtwork.titleImage(source);}catch(IOException ignored){/* A plain card is fine. */}
            Bitmap decoded=title==null?null:decode(context,title);
            // Games with a map-based title (e.g. To the Moon) ship a plain black title image.
            if(decoded==null||blank(decoded)){if(decoded!=null)decoded.recycle();return steamFallback(context,source,id);}
            save(context,file(context,id,".auto.jpg"),decoded);
            return decoded;
        }
        JSONObject system=new JSONObject(new String(source.read("data/System.json",8*1024*1024),StandardCharsets.UTF_8));
        String key=system.optString("encryptionKey","");
        JSONObject advanced=system.optJSONObject("advanced");
        int width=advanced==null?816:advanced.optInt("screenWidth",816);
        int height=advanced==null?624:advanced.optInt("screenHeight",624);
        if(width<=0||height<=0){width=816;height=624;}
        String title1=system.optString("title1Name",""), title2=system.optString("title2Name","");
        if(title1.isEmpty()&&title2.isEmpty()) {
            // A custom title screen may ship only narrow layers; prefer the publisher icon
            // to cropping a stray layer into a full cover.
            Bitmap icon=publisherIcon(source);
            if(icon!=null){save(context,file(context,id,".auto.jpg"),icon);return icon;}
        }
        Bitmap background=titleLayer(source,"img/titles1/",title1,key,width,height,true);
        Bitmap foreground=titleLayer(source,"img/titles2/",title2,key,width,height,false);
        if(background==null&&foreground==null)return steamFallback(context,source,id);
        double scale=Math.min(1.0,(double)MAX_EDGE/Math.max(width,height));
        width=Math.max(1,(int)Math.round(width*scale));height=Math.max(1,(int)Math.round(height*scale));
        Bitmap composed=Bitmap.createBitmap(width,height,Bitmap.Config.RGB_565);
        Canvas canvas=new Canvas(composed);canvas.drawColor(Ui.CARD);
        drawCover(canvas,background,width,height);drawCover(canvas,foreground,width,height);
        if(background!=null)background.recycle();if(foreground!=null)foreground.recycle();
        if(blank(composed)){composed.recycle();return steamFallback(context,source,id);}
        save(context,file(context,id,".auto.jpg"),composed);
        return composed;
    }
    private static final List<String> COVER_NAMES=List.of("cover","cover-art","cover_art","folder");
    private static final List<String> COVER_TYPES=List.of("png","webp","jpg","jpeg");
    /** Look only at standard cover filenames beside the game entry or selected root. */
    static List<String> coverCandidates(String prefix,Collection<String> indexed){
        Map<String,String> paths=new HashMap<>();
        Set<String> ambiguous=new HashSet<>();
        for(String path:indexed){
            String key=path.toLowerCase(Locale.ROOT);
            if(paths.put(key,path)!=null)ambiguous.add(key);
        }
        List<String> candidates=new ArrayList<>();
        for(String parent:prefix.isEmpty()?List.of(""):List.of(prefix,"")) {
            for(String name:COVER_NAMES)for(String ext:COVER_TYPES){
                String key=parent+name+"."+ext;
                if(paths.containsKey(key)&&!ambiguous.contains(key))candidates.add(paths.get(key));
            }
        }
        return candidates;
    }
    private static Bitmap cover(GameSource source){
        for(String path:coverCandidates(source.prefix,source.entries.keySet())){
            GameSource.Entry entry=source.entries.get(path);
            if(entry==null||entry.size()>MAX_BYTES)continue;
            Uri document=android.provider.DocumentsContract.buildDocumentUriUsingTree(source.tree,entry.documentId());
            try(InputStream in=source.context.getContentResolver().openInputStream(document)){
                if(in==null)continue;
                Bitmap picture=decode(source.context,GameSource.readBounded(source.context,in,MAX_BYTES));
                if(picture.getWidth()<96||picture.getHeight()<96||blank(picture)){picture.recycle();continue;}
                return picture;
            }catch(IOException|IllegalArgumentException ignored){/* Existing game cover can be missing or invalid. */}
        }
        return null;
    }
    private static Bitmap publisherIcon(GameSource source){
        String path="icon/icon.png";
        if(source.entry(path)==null)return null;
        try{
            Bitmap icon=decode(source.context,source.read(path,MAX_BYTES));
            if(icon.getWidth()<96||icon.getHeight()<96||blank(icon)){icon.recycle();return null;}
            Bitmap composed=Bitmap.createBitmap(384,216,Bitmap.Config.RGB_565);
            Canvas canvas=new Canvas(composed);canvas.drawColor(Ui.CARD);
            float scale=Math.min(192f/icon.getHeight(),300f/icon.getWidth());
            float w=icon.getWidth()*scale,h=icon.getHeight()*scale;
            canvas.drawBitmap(icon,null,new RectF((384-w)/2,(216-h)/2,(384+w)/2,(216+h)/2),new Paint(Paint.FILTER_BITMAP_FLAG));
            icon.recycle();
            return composed;
        }catch(IOException|IllegalArgumentException ignored){return null;}
    }
    /** A single-colour picture (black title placeholders) is no usable artwork. */
    static boolean blank(Bitmap image){
        int w=image.getWidth(),h=image.getHeight(),low=255,high=0;
        for(int y=0;y<16;y++)for(int x=0;x<16;x++){
            int c=image.getPixel(Math.min(w-1,x*w/16+w/32),Math.min(h-1,y*h/16+h/32));
            int luma=(Color.red(c)*299+Color.green(c)*587+Color.blue(c)*114)/1000;
            low=Math.min(low,luma);high=Math.max(high,luma);
        }
        return high-low<12;
    }
    /**
     * No title image in the game files: try the public Steam store artwork.
     * "Not on Steam" is remembered (.none); being offline is retried later.
     */
    private static Bitmap steamFallback(Context context,GameSource source,String id) throws Exception {
        byte[] bytes;
        try{bytes=SteamArtwork.download(source);}
        catch(SteamArtwork.NotFound e){
            try(OutputStream ignored=new FileOutputStream(file(context,id,".none"))) { }
            return null;
        }
        catch(IOException e){return null;}
        Bitmap image=decode(context,bytes);
        save(context,file(context,id,".auto.jpg"),image);
        return image;
    }
    private static Bitmap titleLayer(GameSource source,String folder,String name,String key,int screenWidth,int screenHeight,boolean fallback) throws Exception {
        List<String> paths=new ArrayList<>();
        if(!name.isEmpty()){
            paths.add(folder+name);
            for(String ext:new String[]{".png",".png_",".rpgmvp",".jpg",".webp"})paths.add(folder+name+ext);
        }
        if(fallback){
            String prefix=(source.prefix+folder).toLowerCase(Locale.ROOT);
            List<TitleCandidate> candidates=new ArrayList<>();
            source.entries.keySet().stream().filter(p->p.toLowerCase(Locale.ROOT).startsWith(prefix))
                .filter(p->p.toLowerCase(Locale.ROOT).matches(".*\\.(png_?|rpgmvp|jpg|jpeg|webp)$"))
                .forEach(p->{
                    String relative=p.substring(source.prefix.length());
                    int[] size=null;
                    try{size=RpgImage.pngSize(source.head(relative,48),key);}catch(IOException ignored){/* ranked last */}
                    candidates.add(new TitleCandidate(relative,size==null?0:size[0],size==null?0:size[1]));
                });
            paths.addAll(rankTitles(candidates,screenWidth,screenHeight));
        }
        for(String path:new LinkedHashSet<>(paths)){
            try {
                if(source.entry(path)!=null)return decode(source.context,RpgImage.decode(source.read(path,MAX_BYTES),key));
            }catch(IOException|IllegalArgumentException ignored){/* Try another title image; artwork must not block the game. */}
        }
        return null;
    }
    record TitleCandidate(String path,int width,int height) {}
    /**
     * The game names no title image (plugin-drawn title screens). Its own artwork usually has
     * the game's screen size; leftover plugin demo layers (often 816x624 or square) and
     * particles do not. Order: exact screen size, same aspect ratio, other full-size images,
     * small sprites last; larger area first, then by name.
     */
    static List<String> rankTitles(List<TitleCandidate> candidates,int screenWidth,int screenHeight){
        double aspect=(double)screenWidth/screenHeight;
        Comparator<TitleCandidate> order=Comparator.<TitleCandidate>comparingInt(c->{
                if(c.width()==screenWidth&&c.height()==screenHeight)return 0;
                if(c.width()<=0||c.height()<=0)return 3;   // size unknown (JPEG/WebP or unreadable)
                if(c.width()*2<screenWidth||c.height()*2<screenHeight)return 4;
                return Math.abs((double)c.width()/c.height()-aspect)<0.02?1:2;
            })
            .thenComparing(Comparator.comparingLong((TitleCandidate c)->(long)c.width()*c.height()).reversed())
            .thenComparing(TitleCandidate::path,String.CASE_INSENSITIVE_ORDER);
        return candidates.stream().sorted(order).map(TitleCandidate::path).collect(java.util.stream.Collectors.toList());
    }
    private static Bitmap decode(Context context,byte[] bytes) throws IOException {
        BitmapFactory.Options size=new BitmapFactory.Options();size.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,size);
        if(size.outWidth<=0||size.outHeight<=0)throw new IOException(AppLanguage.text(context,R.string.image_decode_error));
        BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=1;
        while(Math.max(size.outWidth,size.outHeight)/options.inSampleSize>MAX_EDGE)options.inSampleSize*=2;
        Bitmap image=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
        if(image==null)throw new IOException(AppLanguage.text(context,R.string.image_decode_error));
        return image;
    }
    private static Bitmap readCache(File path) {
        if(!path.isFile())return null;
        BitmapFactory.Options options=new BitmapFactory.Options();options.inPreferredConfig=Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(path.getPath(),options);
    }
    private static void drawCover(Canvas canvas,Bitmap image,int width,int height) {
        if(image==null)return;
        float scale=Math.max((float)width/image.getWidth(),(float)height/image.getHeight());
        float w=image.getWidth()*scale,h=image.getHeight()*scale;
        canvas.drawBitmap(image,null,new RectF((width-w)/2,(height-h)/2,(width+w)/2,(height+h)/2),new Paint(Paint.FILTER_BITMAP_FLAG));
    }
    private static void save(Context context,File path,Bitmap image) throws IOException {
        File tmp=new File(path+".tmp");
        try{
            try(OutputStream out=new FileOutputStream(tmp)){
                if(!image.compress(Bitmap.CompressFormat.JPEG,90,out))throw new IOException(AppLanguage.text(context,R.string.thumbnail_save_error));
            }
            Files.move(tmp.toPath(),path.toPath(),StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(tmp.toPath());}
    }
    static void choose(Context context,String id,Uri uri) throws IOException {
        byte[] bytes;
        try(InputStream input=context.getContentResolver().openInputStream(uri)){
            if(input==null)throw new IOException(AppLanguage.text(context,R.string.image_access_error));
            bytes=GameSource.readBounded(context,input,MAX_BYTES);
        }
        Bitmap original=decode(context,bytes);
        Bitmap image=Bitmap.createBitmap(original.getWidth(),original.getHeight(),Bitmap.Config.RGB_565);
        Canvas canvas=new Canvas(image);canvas.drawColor(Ui.CARD);canvas.drawBitmap(original,0,0,null);
        try{save(context,file(context,id,".custom.jpg"),image);}
        finally{original.recycle();image.recycle();}
    }
    static void useAutomatic(Context context,String id) throws IOException {
        Files.deleteIfExists(file(context,id,".custom.jpg").toPath());invalidateAutomatic(context,id);
    }
    static void invalidateAutomatic(Context context,String id) throws IOException {
        Files.deleteIfExists(file(context,id,".auto.jpg").toPath());
        Files.deleteIfExists(file(context,id,".none").toPath());
    }
}
