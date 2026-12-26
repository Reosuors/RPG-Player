package pl.padport.app;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/** Android read-only document adapter. Library entries retain a URI and immutable content identity. */
final class RenPyApkSource {
    private RenPyApkSource(){}
    static final class ImportException extends IOException {ImportException(String text){super(text);}}
    static GameSource select(Context context,Uri uri)throws Exception {
        String title=title(context,uri);
        try(RenPyApkArchive archive=snapshot(context,uri)){
            var runtime=archive.runtime();
            if(!RenPyDesktopRunner.available(context,runtime))throw new ImportException(AppLanguage.text(context,R.string.vn_renpy_apk_missing_runner));
            GameSource record=GameSource.forApk(context,uri,title,archive.fingerprint,runtime);
            // Fully stage once before adding the card; do not retain the raw APK or staged cache between sessions.
            try(RenPyDesktopRunner ignored=stage(context,archive,runtime)){return record;}
        }
    }
    static RenPyDesktopRunner reopen(GameSource entry)throws IOException {
        try(RenPyApkArchive archive=snapshot(entry.context,entry.tree)){
            if(!entry.apkFingerprint.equals(archive.fingerprint)||entry.apkRuntime!=archive.runtime())
                throw new IOException("Selected APK changed; choose the new file again");
            return stage(entry.context,archive,entry.apkRuntime);
        }
    }
    private static RenPyDesktopRunner stage(Context context,RenPyApkArchive source,RenPyContentImport.TrustedRuntime engine)throws IOException {
        return RenPyDesktopRunner.stage(context.getApplicationContext(),source,RenPyContentImport.Layout.ANDROID_ASSETS,engine);
    }
    private static RenPyApkArchive snapshot(Context context,Uri uri)throws IOException {
        if(!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()))throw new IOException("Select an APK document");
        File cache=new File(context.getCacheDir(),"renpy-apk-snapshots");
        if(!cache.isDirectory()&&!cache.mkdirs())throw new IOException("Cannot open private package cache");
        File[] old=cache.listFiles(f->f.isFile()&&f.getName().startsWith("renpy-apk-")&&f.getName().endsWith(".tmp")&&
            f.lastModified()<System.currentTimeMillis()-24L*60*60*1000);
        if(old!=null)for(File f:old)f.delete();
        try(InputStream in=context.getContentResolver().openInputStream(uri)){
            if(in==null)throw new IOException("Cannot read document");
            return RenPyApkArchive.copy(in,cache.toPath());
        }
    }
    private static String title(Context context,Uri uri)throws IOException {
        if(!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()))throw new IOException("Select an APK document");
        String name=null;
        try(var query=context.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(query!=null&&query.moveToFirst())name=query.getString(0);
        }
        if(name==null||!name.toLowerCase(Locale.ROOT).endsWith(".apk"))throw new ImportException(AppLanguage.text(context,R.string.vn_renpy_apk_choose));
        titleCheck(name);
        String stem=name.substring(0,name.length()-4).trim();
        return stem.isEmpty()?AppLanguage.text(context,R.string.vn_renpy_apk_file):stem.substring(0,Math.min(160,stem.length()));
    }
    private static void titleCheck(String name)throws IOException{
        if(name.length()>240||name.chars().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT||c=='/'||c=='\\'))
            throw new IOException("Invalid APK file name");
    }
}
