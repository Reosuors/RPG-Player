package pl.padport.app;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Private scratch snapshot of one stock Ren'Py APK. Never exposes package code to the player. */
final class RenPyApkArchive implements RenPyContentImport.Source, AutoCloseable {
    static final long ARCHIVE_LIMIT=256L*1024*1024;
    static final int MAX_ENTRIES=26000;
    private static final long MAX_DIRECTORY=8L*1024*1024;
    private static final String PREFIX="assets/x-game/", MARKER=PREFIX+"x-script_version.txt";
    private final Path snapshot;
    private final ZipFile zip;
    private final Map<String,ZipEntry> game;
    private final List<RenPyContentImport.Entry> index;
    final String fingerprint;

    private RenPyApkArchive(Path path,ZipFile zip,String fingerprint,int expectedCount)throws IOException{
        this.snapshot=path;this.zip=zip;this.fingerprint=fingerprint;
        Map<String,ZipEntry> retained=new LinkedHashMap<>();List<RenPyContentImport.Entry> listed=new ArrayList<>();
        boolean packageManifest=false, runtimeMarker=false;int count=0;
        for(var it=zip.entries();it.hasMoreElements();){
            interrupted();var e=it.nextElement();String name=e.getName();
            if(++count>MAX_ENTRIES)throw new IOException("APK contains too many entries");
            if(e.isDirectory())continue;
            if(name.equals("AndroidManifest.xml")){
                if(packageManifest)throw new IOException("Duplicate package manifest");
                packageManifest=true;
            }else if(name.equals("assets/private.mp3")){
                if(runtimeMarker)throw new IOException("Duplicate package runtime marker");
                runtimeMarker=true;listed.add(new RenPyContentImport.Entry(name,e.getSize()));
            }else if(name.startsWith(PREFIX)){
                if(retained.put(name,e)!=null)throw new IOException("Duplicate game asset name");
                listed.add(new RenPyContentImport.Entry(name,e.getSize()));
            }
        }
        if(count!=expectedCount||!packageManifest||!runtimeMarker||!retained.containsKey(MARKER))throw new IOException("Not a supported standalone Ren'Py package");
        index=List.copyOf(listed);game=Collections.unmodifiableMap(retained);
    }

    static RenPyApkArchive copy(InputStream input,Path cache)throws IOException {
        Path snapshot=Files.createTempFile(cache,"renpy-apk-",".tmp");ZipFile zip=null;boolean finished=false;
        try{
            MessageDigest digest;
            try{digest=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IOException(e);}
            try(var out=Files.newOutputStream(snapshot)){
                byte[] buffer=new byte[32768];long bytes=0;
                for(int n;(n=input.read(buffer))!=-1;){
                    interrupted();
                    if(n==0||(bytes+=n)>ARCHIVE_LIMIT)throw new IOException("APK exceeds the import limit");
                    digest.update(buffer,0,n);out.write(buffer,0,n);
                }
            }
            int count=boundedDirectory(snapshot.toFile());
            zip=new ZipFile(snapshot.toFile());
            StringBuilder hash=new StringBuilder(64);
            for(byte b:digest.digest())hash.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));
            RenPyApkArchive archive=new RenPyApkArchive(snapshot,zip,hash.toString(),count);
            finished=true;return archive;
        }finally{
            if(!finished)try{if(zip!=null)zip.close();}finally{Files.deleteIfExists(snapshot);}
        }
    }

    /** Budget the directory before ZipFile allocates its index; ZIP64 and split packages are not needed. */
    private static int boundedDirectory(File file)throws IOException {
        try(var in=new RandomAccessFile(file,"r")){
            long end=in.length();int size=(int)Math.min(end,22+65535);byte[] tail=new byte[size];
            in.seek(end-size);in.readFully(tail);
            for(int i=size-22;i>=0;i--){
                if(u32(tail,i)!=0x06054b50L||i+22+u16(tail,i+20)!=size)continue;
                int count=u16(tail,i+10);long bytes=u32(tail,i+12),offset=u32(tail,i+16);
                if(u16(tail,i+4)!=0||u16(tail,i+6)!=0||u16(tail,i+8)!=count||count<1||count>MAX_ENTRIES||
                    bytes<46L*count||bytes>MAX_DIRECTORY||offset+bytes!=end-size+i)
                    throw new IOException("Unsupported or oversized APK directory");
                return count;
            }
            throw new IOException("Incomplete APK archive");
        }
    }
    private static int u16(byte[] a,int i){return (a[i]&255)|((a[i+1]&255)<<8);}
    private static long u32(byte[] a,int i){return u16(a,i)|((long)u16(a,i+2)<<16);}
    private static void interrupted()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();}
    RenPyContentImport.TrustedRuntime runtime()throws IOException{
        try(var in=open(MARKER)){
            byte[] first=new byte[65];int len=0;
            while(len<first.length){int n=in.read(first,len,first.length-len);if(n<0)break;if(n==0)throw new IOException("Version read stalled");len+=n;}
            byte[] raw=java.util.Arrays.copyOf(first,len);
            for(var engine:RenPyContentImport.TrustedRuntime.values())if(RenPyContentImport.supportedVersion(raw,engine))return engine;
            throw new IOException("No exact trusted Ren'Py runtime for this APK");
        }
    }
    @Override public Collection<RenPyContentImport.Entry> entries(){return index;}
    @Override public InputStream open(String name)throws IOException{
        interrupted();
        var e=game.get(name);
        if(e==null||!RenPyContentImport.allowedAndroidRead(name))throw new IOException("Not a game asset");
        return zip.getInputStream(e);
    }
    @Override public void close()throws IOException{try{zip.close();}finally{Files.deleteIfExists(snapshot);}}
}
