package pl.padport.app;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/**
 * SAF tree of the game folder. Keeps an index of document IDs, not a second copy of the game.
 * Games are only read; the one exception is {@link #delete}, used for PC-only runtime files
 * after the user confirmed the list (PcRuntimeFiles).
 */
final class GameSource {
    final Context context;
    final Uri tree;
    final String id;
    final String rootDocumentId;
    String title,engine,prefix="",webEntry="index.html";
    /** RPG Maker XP/VX/VX Ace (RGSS): executable base name and RGSS version; null/0 for MV/MZ. */
    String exec;
    int rgss;
    volatile FolderSaves.Candidate autoFolderSaves;
    /** True when the batch must replace the engine's saves instead of filling empty slots. */
    volatile boolean replaceFolderSaves;
    boolean manualFolderSaves; // activity thread only
    static final String RENPY_APK="Ren'Py APK";
    final String apkFingerprint;
    final RenPyContentImport.TrustedRuntime apkRuntime;
    static final String RENPY_DESKTOP="Ren'Py Desktop";
    static final String RENPY_MARKER="game/script_version.txt";
    private static final int MAX_DOCUMENTS=26000;
    static final String CLASSIC = "2000/2003";
    final Map<String,Entry> entries=new LinkedHashMap<>();
    final Map<String,String> caseIndex=new HashMap<>();
    record Entry(String documentId,long size) {}
    private record Dir(String id,String path) {}

    GameSource(Context c,Uri uri) throws Exception {this(c,uri,DocumentsContract.getTreeDocumentId(uri));}
    GameSource(Context c,Uri tree,String root) throws Exception {
        context=c;this.tree=tree;rootDocumentId=root;apkFingerprint=null;apkRuntime=null;
        Uri identity=root.equals(DocumentsContract.getTreeDocumentId(tree))?tree:DocumentsContract.buildTreeDocumentUri(tree.getAuthority(),root);
        id=identity(identity.toString());
    }
    static GameSource forApk(Context context,Uri document,String title,String fingerprint,RenPyContentImport.TrustedRuntime runtime)throws Exception {
        return new GameSource(context,document,title,fingerprint,runtime);
    }
    private GameSource(Context c,Uri document,String name,String fingerprint,RenPyContentImport.TrustedRuntime runtime)throws Exception {
        if(!"content".equals(document.getScheme())||!fingerprint.matches("[a-f0-9]{64}")||runtime==null)throw new IOException("Invalid package source");
        context=c;tree=document;rootDocumentId=null;engine=RENPY_APK;apkFingerprint=fingerprint;apkRuntime=runtime;title=name;
        id=identity("renpy-apk:"+fingerprint);
    }
    static String identity(String value) throws Exception {
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder name=new StringBuilder();
        for(int i=0;i<12;i++)name.append(String.format(Locale.ROOT,"%02x",digest[i]));
        return name.toString();
    }
    static GameSource forRecord(Context c,JSONObject metadata) throws Exception {
        Uri tree=Uri.parse(metadata.getString("uri"));
        if(RENPY_APK.equals(metadata.optString("engine")))return forApk(c,tree,metadata.getString("title"),metadata.getString("archiveSha256"),
            RenPyContentImport.TrustedRuntime.valueOf(metadata.getString("runner")));
        return new GameSource(c,tree,metadata.optString("rootDocumentId",DocumentsContract.getTreeDocumentId(tree)));
    }
    String origin() {return "https://g"+id+".padport.local";}
    void scan() throws Exception {
        entries.clear();caseIndex.clear();
        ContentResolver resolver=context.getContentResolver();
        ArrayDeque<Dir> queue=new ArrayDeque<>();
        queue.add(new Dir(rootDocumentId,""));
        Set<String> visited=new HashSet<>();
        int count=0;
        while(!queue.isEmpty()) {
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            Dir dir=queue.remove();
            if(!visited.add(dir.id())) continue;
            Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,dir.id());
            String[] columns={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE};
            try(Cursor cursor=resolver.query(children,columns,null,null,null)) {
                if(cursor==null) throw new IOException(AppLanguage.text(context,R.string.folder_read_error));
                while(cursor.moveToNext()) {
                    String doc=cursor.getString(0), name=cursor.getString(1), type=cursor.getString(2);
                    if(++count>MAX_DOCUMENTS)throw new IOException(AppLanguage.text(context,R.string.batch_limit));
                    if(doc==null||name==null||name.isBlank()||name.contains("/")||name.contains("\\")||name.equals(".")||name.equals(".."))continue;
                    String path=dir.path()+name;
                    if(DocumentsContract.Document.MIME_TYPE_DIR.equals(type)) queue.add(new Dir(doc,path+"/"));
                    else {
                        if(entries.containsKey(path))throw new IOException("Duplicate folder entry");
                        recordEntry(path,new Entry(doc,cursor.isNull(3)?-1:cursor.getLong(3)));
                    }
                }
            }
        }
        identify();
        saveIndex();
    }
    void recordEntry(String path,Entry entry){
        entries.put(path,entry);String lower=path.toLowerCase(Locale.ROOT);
        if(caseIndex.containsKey(lower))caseIndex.put(lower,"");else caseIndex.put(lower,path);
    }
    void identify() throws Exception {
        prefix="";webEntry="index.html";exec=null;rgss=0;
        String rootEngine=webEngine(""), alternateEngine=webEngine("www/");
        if(rootEngine==null&&alternateEngine==null) {
            if (hasClassicHeader("RPG_RT.ldb", "LcfDataBase") && hasClassicHeader("RPG_RT.lmt", "LcfMapTree")) {
                engine=CLASSIC;
                String treeName=folderName(context.getContentResolver());
                title=treeName==null||treeName.trim().isEmpty()?"RPG Maker "+CLASSIC:treeName;
                return;
            }
            RgssGame.Info info=RgssGame.detect(new RgssGame.Files(){
                public Collection<String> paths(){return entries.keySet();}
                public byte[] read(String path) throws IOException {return GameSource.this.read(path,1024*1024);}
            });
            if(info!=null) {
                exec=info.exec();rgss=info.version();engine=info.engine();title=info.title();
                return;
            }
        }
        if(rootEngine==null&&alternateEngine==null&&(identifyRenPyWeb()||identifyRenPyDesktop(false)||identifyTwine()))return;
        if(rootEngine==null&&alternateEngine==null)throw new IOException(AppLanguage.text(context,
            find("index.html")==null&&find("www/index.html")==null?R.string.index_missing:R.string.unsupported_engine));
        prefix=rootEngine!=null?"":"www/";engine=rootEngine!=null?rootEngine:alternateEngine;
        JSONObject system=new JSONObject(new String(read("data/System.json",8*1024*1024),StandardCharsets.UTF_8));
        title=system.optString("gameTitle","RPG Maker "+engine);
        if(title.trim().isEmpty()) title="RPG Maker "+engine;
    }
    boolean identifyRenPyWeb() throws IOException {
        if(!RenPyWebExport.hasFiles(path->find(path)!=null))return false;
        Entry page=find("index.html"), zip=find("game.zip");
        if(page.size()>RenPyWebExport.HTML_LIMIT||zip.size()>RenPyWebExport.ZIP_LIMIT)
            throw new IOException(AppLanguage.text(context,R.string.vn_renpy_size));
        String titleText=RenPyWebExport.title(new String(read("index.html",RenPyWebExport.HTML_LIMIT),StandardCharsets.UTF_8));
        if(titleText==null||!RenPyWebExport.wasm(head("renpy.wasm",4))||!RenPyWebExport.zip(head("game.zip",4)))return false;
        engine=RenPyWebExport.ENGINE;webEntry="index.html";
        title=android.text.Html.fromHtml(titleText,android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim();
        if(title.isEmpty())title=RenPyWebExport.ENGINE;
        return true;
    }
    boolean isRenPyWeb(){return RenPyWebExport.ENGINE.equals(engine);}
    boolean isRenPyDesktop(){return RENPY_DESKTOP.equals(engine);}
    boolean isRenPyApk(){return RENPY_APK.equals(engine);}
    boolean usesTrustedRunner(){return isRenPyDesktop()||isRenPyApk();}
    boolean isRenPy(){return isRenPyWeb()||usesTrustedRunner();}
    boolean isVisualNovel(){return isTwine()||isRenPy();}
    boolean identifyRenPyDesktop(boolean shallow) throws IOException {
        if(!entries.containsKey(RENPY_MARKER)||!entries.keySet().stream().anyMatch(GameSource::desktopExe))return false;
        if(shallow){if(!RenPyContentImport.supportedVersion(head(RENPY_MARKER,65)))return false;}
        else try{RenPyContentImport.inspect(desktopSource(),RenPyContentImport.Layout.DESKTOP);}
        catch(IOException invalid){throw new IOException(AppLanguage.text(context,R.string.vn_renpy_desktop_content),invalid);}
        if(!RenPyDesktopRunner.available(context))throw new IOException(AppLanguage.text(context,R.string.vn_renpy_desktop_runner));
        engine=RENPY_DESKTOP;webEntry="index.html";
        String name=folderName(context.getContentResolver());
        title=name==null||name.trim().isEmpty()?engine:name.trim();
        return true;
    }
    static boolean desktopExe(String name){return !name.contains("/")&&name.toLowerCase(Locale.ROOT).endsWith(".exe");}
    RenPyContentImport.Source desktopSource(){
        var items=new ArrayList<RenPyContentImport.Entry>();
        for(var e:entries.entrySet())if(e.getKey().startsWith("game/")||desktopExe(e.getKey()))
            items.add(new RenPyContentImport.Entry(e.getKey(),e.getValue().size()));
        return new RenPyContentImport.Source(){
            public Collection<RenPyContentImport.Entry> entries(){return items;}
            public InputStream open(String exact)throws IOException{
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                Entry e=GameSource.this.entries.get(exact);
                if(e==null)throw new FileNotFoundException(exact);
                return openDocument(e,exact);
            }
        };
    }
    boolean identifyTwine() throws IOException {
        String entry=null, rawTitle=null;
        List<String> candidates=entries.keySet().stream().filter(TwineExport::filename).sorted().limit(17).collect(java.util.stream.Collectors.toList());
        if(candidates.size()>16)return false;
        for(String path:candidates){
            Entry file=entries.get(path);
            if(file.size()==0||file.size()>TwineExport.HTML_LIMIT)continue;
            String detected=TwineExport.title(new String(head(path,TwineExport.PROBE_LIMIT),StandardCharsets.UTF_8));
            if(detected==null)continue;
            if(entry!=null)throw new IOException(AppLanguage.text(context,R.string.vn_one_story));
            entry=path;rawTitle=detected;
        }
        if(entry==null)return false;
        engine=TwineExport.ENGINE;webEntry=entry;
        title=android.text.Html.fromHtml(rawTitle,android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim();
        if(title.isEmpty())title=entry.substring(0,entry.length()-5);
        return true;
    }
    boolean isTwine(){return TwineExport.ENGINE.equals(engine);}
    String webEngine(String path){
        if(find(path+"index.html")==null||find(path+"data/System.json")==null)return null;
        return find(path+"js/rmmz_core.js")!=null?"MZ":find(path+"js/rpg_core.js")!=null?"MV":null;
    }
    private String folderName(ContentResolver resolver) {
        String treeName=null;
        Uri root=DocumentsContract.buildDocumentUriUsingTree(tree,rootDocumentId);
        try(Cursor cursor=resolver.query(root,new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},null,null,null)) {
            if(cursor!=null&&cursor.moveToFirst()) treeName=cursor.getString(0);
        }
        return treeName;
    }
    private Entry find(String name) {
        Entry entry=entries.get(name);
        if(entry!=null) return entry;
        String original=caseIndex.get(name.toLowerCase(Locale.ROOT));
        return original==null || original.isEmpty()?null:entries.get(original);
    }
    /** Only expose stock game art that the existing file index can resolve. */
    JSONArray cheatArt(){
        JSONArray art=new JSONArray();
        String faces=prefix+"img/faces/", icon=prefix+"img/system/iconset";
        Set<String> seen=new HashSet<>();
        for(var e:entries.entrySet()){
            if(art.length()>=4096)break;
            String path=e.getKey(),lower=path.toLowerCase(Locale.ROOT);if(e.getValue().size()==0L)continue;
            if((lower.equals(icon+".png")||lower.equals(icon+".png_")||lower.equals(icon+".rpgmvp"))){
                if(seen.add("%iconset"))art.put("%iconset");continue;
            }
            if(!lower.startsWith(faces))continue;
            String rest=path.substring(faces.length());int dot=rest.lastIndexOf('.');if(dot<1||rest.indexOf('/')>=0)continue;
            String type=rest.substring(dot).toLowerCase(Locale.ROOT);
            if(type.equals(".png")||type.equals(".png_")||type.equals(".rpgmvp")){
                String name=rest.substring(0,dot).toLowerCase(Locale.ROOT);
                if(name.length()<=256&&seen.add(name))art.put(name);
            }
        }
        return art;
    }
    Entry entry(String relative) {return find(mimePath(relative));}
    String mimePath(String relative) {return AssetPaths.pick(relative,prefix,path->find(path)!=null);}
    InputStream open(String relative) throws IOException {
        Entry entry=entry(relative);
        if(entry==null) throw new FileNotFoundException(relative);
        return openDocument(entry,relative);
    }
    private InputStream openDocument(Entry entry,String relative)throws IOException{
        InputStream stream=context.getContentResolver().openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree,entry.documentId()));
        if(stream==null) throw new IOException(AppLanguage.text(context,R.string.file_open_error,relative));
        return stream;
    }
    byte[] read(String relative,int limit) throws IOException {
        try(InputStream in=open(relative)) {return readBounded(context,in,limit);}
    }
    /** The first {@code count} bytes (fewer for shorter files). */
    byte[] head(String relative,int count) throws IOException {
        try(InputStream in=open(relative)) {
            byte[] buffer=new byte[count];int total=0,n;
            while(total<count&&(n=in.read(buffer,total,count-total))!=-1)total+=n;
            return Arrays.copyOf(buffer,total);
        }
    }
    static byte[] readBounded(InputStream in,int limit) throws IOException {
        return readBounded(null,in,limit);
    }
    static byte[] readBounded(Context context,InputStream in,int limit) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buffer=new byte[16384];int n;
        while((n=in.read(buffer))!=-1) {
            if(out.size()+n>limit) throw new IOException(context==null?"File exceeds limit of "+limit+" bytes":AppLanguage.text(context,R.string.file_too_large,limit));
            out.write(buffer,0,n);
        }
        return out.toByteArray();
    }
    JSONObject metadata() throws Exception {
        JSONObject result=new JSONObject().put("id",id).put("uri",tree.toString()).put("title",title).put("engine",engine).put("prefix",prefix);
        if(isRenPyApk())return result.put("archiveSha256",apkFingerprint).put("runner",apkRuntime.name());
        if(!rootDocumentId.equals(DocumentsContract.getTreeDocumentId(tree)))result.put("rootDocumentId",rootDocumentId);
        if(isTwine())result.put("webEntry",webEntry);
        if(exec!=null) result.put("exec",exec).put("rgss",rgss);
        return result;
    }
    /** Indexed files: path relative to the picked folder -> size in bytes (-1 if unknown). */
    Map<String,Long> sizes(){
        Map<String,Long> result=new LinkedHashMap<>();
        for(var e:entries.entrySet())result.put(e.getKey(),e.getValue().size());
        return result;
    }
    /** Deletes indexed files; returns the paths that could not be deleted. Call scan() afterwards. */
    List<String> delete(List<String> paths){
        List<String> failed=new ArrayList<>();
        ContentResolver resolver=context.getContentResolver();
        for(String path:paths){
            Entry entry=entries.get(path);
            if(entry==null)continue;
            try{
                if(!DocumentsContract.deleteDocument(resolver,DocumentsContract.buildDocumentUriUsingTree(tree,entry.documentId())))failed.add(path);
            }catch(Exception e){failed.add(path);}
        }
        return failed;
    }
    private boolean hasClassicHeader(String path,String magic) throws IOException {
        if(find(path)==null)return false;
        return classicHeader(head(path,magic.length()+1),magic);
    }
    static boolean classicHeader(byte[] raw,String magic){
        return raw.length==magic.length()+1&&raw[0]==magic.length()
            &&magic.equals(new String(raw,1,magic.length(),StandardCharsets.US_ASCII));
    }
    boolean isClassic(){return CLASSIC.equals(engine);}
    boolean isRgss(){return exec!=null;}
    int rgssVersion(){return rgss;}
    private File indexFile() {return new File(context.getFilesDir(),"index-"+id+".json");}
    private void saveIndex() throws Exception {
        JSONObject obj=metadata();JSONArray files=new JSONArray();
        for(var e:entries.entrySet()) files.put(new JSONArray().put(e.getKey()).put(e.getValue().documentId()).put(e.getValue().size()));
        obj.put("files",files);
        File tmp=new File(indexFile()+".tmp");
        try(OutputStream out=new FileOutputStream(tmp)) {out.write(obj.toString().getBytes(StandardCharsets.UTF_8));}
        java.nio.file.Files.move(tmp.toPath(),indexFile().toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
    static GameSource restore(Context c,JSONObject metadata) throws Exception {
        GameSource s=forRecord(c,metadata);
        if(!s.id.equals(metadata.optString("id")))throw new IOException("Game folder identity changed");
        if(s.isRenPyApk())return s; // Reopened and verified by RenPyApkSource before any runner is mounted.
        JSONObject index;
        try(InputStream in=new FileInputStream(s.indexFile())) {index=new JSONObject(new String(readBounded(c,in,32*1024*1024),StandardCharsets.UTF_8));}
        s.title=index.getString("title");s.engine=index.getString("engine");s.prefix=index.getString("prefix");
        if(s.isTwine()){s.webEntry=index.getString("webEntry");if(!TwineExport.filename(s.webEntry))throw new IOException("Invalid story entry");}
        s.exec=index.has("exec")?index.getString("exec"):null;s.rgss=index.optInt("rgss",0);
        JSONArray files=index.getJSONArray("files");
        for(int i=0;i<files.length();i++) {
            JSONArray entry=files.getJSONArray(i);String path=entry.getString(0);
            s.recordEntry(path,new Entry(entry.getString(1),entry.getLong(2)));
        }
        // Fail early for revoked folder permissions, instead of leaving a black screen.
        try(InputStream ignored=s.open(s.isClassic()?"RPG_RT.ldb":s.isRgss()?s.exec+".ini":s.isRenPyDesktop()?RENPY_MARKER:s.webEntry)) { }
        return s;
    }
}
