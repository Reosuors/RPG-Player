package pl.padport.app;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Pure content staging for a separate, pinned WASM interpreter. Never executes an imported host program. */
final class RenPyContentImport {
    enum Layout { DESKTOP, ANDROID_ASSETS }
    enum TrustedRuntime {
        RENPY_8_6_2(8,6,2), RENPY_8_5_3(8,5,3);
        final Pattern version;
        TrustedRuntime(int major,int minor,int patch){
            version=Pattern.compile("\\(\\s*"+major+"\\s*,\\s*"+minor+"\\s*,\\s*"+patch+"\\s*\\)");
        }
    }
    record Entry(String name, long bytes) {}
    interface Source {
        Collection<Entry> entries();
        InputStream open(String name) throws IOException;
    }
    record Member(String original, String target, long bytes) {}
    record Plan(Layout layout, List<Member> game, long bytes) {}
    static final long GAME_LIMIT=96L*1024*1024;
    private static final long RUNTIME_LIMIT=24L*1024*1024;
    private static final int MAX_GAME_MEMBERS=4000, MAX_INDEX=26000;
    private static final Pattern DRIVE=Pattern.compile("[a-zA-Z]:.*");
    private static final Set<String> TYPES=Set.of("rpyc","rpym","rpymc","rpa","png","jpg","jpeg","webp","avif","bmp","gif","svg","ico",
        "mp3","mp4","m4a","ogg","oga","opus","wav","flac","webm","ogv","ttf","otf","ttc","woff","woff2","txt","json","csv");

    private RenPyContentImport() {}

    /** Desktop source must already be rooted at the game distribution; APK source is its untouched ZIP index. */
    static boolean supportedVersion(byte[] raw){
        return supportedVersion(raw,TrustedRuntime.RENPY_8_6_2);
    }
    static boolean supportedVersion(byte[] raw,TrustedRuntime runtime){
        return raw.length<=64&&runtime.version.matcher(new String(raw,StandardCharsets.US_ASCII).trim()).matches();
    }

    static Plan inspect(Source source,Layout layout)throws IOException {
        return inspect(source,layout,TrustedRuntime.RENPY_8_6_2);
    }
    static Plan inspect(Source source,Layout layout,TrustedRuntime runtime)throws IOException {
        Collection<Entry> entries=source.entries();
        if(entries.size()>MAX_INDEX)throw new IOException("Too many entries");
        String marker=layout==Layout.DESKTOP?"game/script_version.txt":"assets/x-game/x-script_version.txt";
        String prefix=layout==Layout.DESKTOP?"game/":"assets/x-game/";
        int markerCount=0;long used=0;
        boolean launcher=false,androidBootstrap=false,compiled=false;
        Set<String> names=new HashSet<>();List<Member> game=new ArrayList<>();
        for(Entry entry:entries){
            String name=entry.name();
            if(!name.contains("/")&&name.toLowerCase(Locale.ROOT).endsWith(".exe"))launcher=true;
            if(name.equals("assets/private.mp3"))androidBootstrap=true;
            if(name.equals(marker))markerCount++;
            if(!name.startsWith(prefix)||name.endsWith("/"))continue;
            String path=gamePath(name.substring(prefix.length()),layout);
            if(path==null)continue;
            String key=path.toLowerCase(Locale.ROOT);
            if(!names.add(key))throw new IOException("Ambiguous game asset path");
            if(entry.bytes()<0||entry.bytes()>GAME_LIMIT-used||game.size()>=MAX_GAME_MEMBERS)throw new IOException("Game content exceeds staging limits");
            used+=entry.bytes();
            if(key.endsWith(".rpyc")||key.endsWith(".rpa"))compiled=true;
            game.add(new Member(name,path,entry.bytes()));
        }
        for(String path:names){
            for(int end=path.lastIndexOf('/');end>=0;end=path.lastIndexOf('/',end-1)){
                if(names.contains(path.substring(0,end)))throw new IOException("Game asset shadows a directory");
            }
        }
        if((layout==Layout.DESKTOP&&!launcher)||(layout==Layout.ANDROID_ASSETS&&!androidBootstrap)||!compiled||markerCount!=1)
            throw new IOException("Not a supported Ren'Py distribution layout");
        try(InputStream in=source.open(marker)){
            byte[] head=new byte[65];int len=0;
            while(len<head.length){
                int n=in.read(head,len,head.length-len);if(n<0)break;
                if(n==0)throw new IOException("Version read stalled");
                len+=n;
            }
            if(!supportedVersion(java.util.Arrays.copyOf(head,len),runtime))throw new IOException("Ren'Py runtime version does not match");
        }
        return new Plan(layout,Collections.unmodifiableList(game),used);
    }

    private static final String APK_PREFIX="assets/x-game/";
    static boolean allowedAndroidRead(String name)throws IOException {
        return name.startsWith(APK_PREFIX)&&gamePath(name.substring(APK_PREFIX.length()),Layout.ANDROID_ASSETS)!=null;
    }

    /** A stock name mapping only, with no access to Android package runtime data or interpreter files. */
    private static String gamePath(String relative,Layout layout)throws IOException {
        String[] parts=components(relative);
        if(layout==Layout.ANDROID_ASSETS){
            for(int i=0;i<parts.length;i++){
                if(!parts[i].startsWith("x-")||parts[i].length()<=2)throw new IOException("Unknown Android game asset naming");
                parts[i]=parts[i].substring(2);
            }
            components(String.join("/",parts));
        }
        if(parts[0].equalsIgnoreCase("cache")||parts[0].equalsIgnoreCase("saves"))return null;
        String leaf=parts[parts.length-1];int i=leaf.lastIndexOf('.');
        if(i<1||!TYPES.contains(leaf.substring(i+1).toLowerCase(Locale.ROOT)))return null;
        return "game/"+String.join("/",parts);
    }

    private static String[] components(String path)throws IOException {
        if(path.length()>384||path.contains("\\")||path.startsWith("/")||DRIVE.matcher(path).matches()||path.chars().anyMatch(c->c<32||c==127))
            throw new IOException("Invalid path");
        String[] parts=path.split("/",-1);
        if(parts.length>20)throw new IOException("Game asset path too deep");
        for(String p:parts)if(p.isEmpty()||p.equals(".")||p.equals("..")||p.contains(":"))throw new IOException("Invalid path component");
        return parts;
    }

    /** pinnedDigest must come from an app-owned engine manifest, not the selected archive. Output must be app-private. */
    static void stage(Source source,Layout layout,Path trustedBootstrap,byte[] pinnedDigest,Path output)throws IOException {
        stage(source,layout,TrustedRuntime.RENPY_8_6_2,trustedBootstrap,pinnedDigest,output);
    }
    static void stage(Source source,Layout layout,TrustedRuntime engine,Path trustedBootstrap,byte[] pinnedDigest,Path output)throws IOException {
        Plan plan=inspect(source,layout,engine);
        checkBootstrap(trustedBootstrap,pinnedDigest);
        Path temp=Files.createTempFile(output.toAbsolutePath().getParent(),"renpy-staging-",".zip");
        try{
            try(ZipFile trusted=new ZipFile(trustedBootstrap.toFile());
                ZipOutputStream out=new ZipOutputStream(Files.newOutputStream(temp))){
                if(trusted.size()>MAX_GAME_MEMBERS)throw new IOException("Too many bootstrap entries");
                Enumeration<? extends ZipEntry> list=trusted.entries();
                long runtime=0;boolean startup=false;Set<String> names=new HashSet<>();
                while(list.hasMoreElements()){
                    ZipEntry entry=list.nextElement();String name=entry.getName();
                    if(entry.isDirectory())continue;
                    if(!name.equals("main.py")&&!name.startsWith("renpy/"))throw new IOException("Unexpected bootstrap file");
                    components(name);
                    if(!names.add(name)||entry.getSize()<0||entry.getSize()>RUNTIME_LIMIT-runtime)throw new IOException("Invalid bootstrap entry");
                    if(name.equals("main.py"))startup=true;
                    runtime+=entry.getSize();
                    try(InputStream in=trusted.getInputStream(entry)){write(out,name,in,entry.getSize());}
                }
                if(!startup||runtime==0)throw new IOException("Incomplete bootstrap");
                out.putNextEntry(new ZipEntry("game/"));out.closeEntry();
                for(Member file:plan.game()){
                    try(InputStream in=source.open(file.original())){write(out,file.target(),in,file.bytes());}
                }
            }
            if(Files.size(temp)>RenPyWebExport.ZIP_LIMIT)throw new IOException("Game archive exceeds player limit");
            Files.move(temp,output,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(temp);}
    }

    private static void checkBootstrap(Path bootstrap,byte[] expected)throws IOException {
        if(expected==null||expected.length!=32||Files.size(bootstrap)>RUNTIME_LIMIT)throw new IOException("Invalid engine pack");
        try{
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(InputStream in=Files.newInputStream(bootstrap)){
                byte[] buf=new byte[16384];long total=0;
                for(int n;(n=in.read(buf))!=-1;){
                    if(n==0)throw new IOException("Engine read stalled");
                    total+=n;if(total>RUNTIME_LIMIT)throw new IOException("Engine pack size exceeded");
                    digest.update(buf,0,n);
                }
            }
            if(!MessageDigest.isEqual(expected,digest.digest()))throw new IOException("Unverified engine pack");
        }catch(NoSuchAlgorithmException e){throw new IOException("SHA-256 missing",e);}
    }

    private static void write(ZipOutputStream out,String name,InputStream in,long declared)throws IOException {
        out.putNextEntry(new ZipEntry(name));byte[] buf=new byte[16384];long left=declared;
        for(int n;(n=in.read(buf))!=-1;){
            if(n==0||n>left)throw new IOException("Game content size changed");
            out.write(buf,0,n);left-=n;
        }
        if(left!=0)throw new IOException("Truncated game content");
        out.closeEntry();
    }
}
