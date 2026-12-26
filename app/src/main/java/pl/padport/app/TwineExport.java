package pl.padport.app;

import java.util.Locale;
import java.util.regex.Pattern;

/** Bounded marker check for the stock Twine 2 SugarCube 2.37 HTML export. Not an HTML sanitizer. */
final class TwineExport {
    static final String ENGINE="Twine / SugarCube";
    static final int PROBE_LIMIT=512*1024, HTML_LIMIT=16*1024*1024;
    private static final Pattern META=Pattern.compile("<meta\\s+name=[\"']application-name[\"']\\s+content=[\"']SugarCube[\"']\\s*/?>",Pattern.CASE_INSENSITIVE);
    private static final Pattern STORY=Pattern.compile("<tw-storydata\\s+([^>]{1,4096})>",Pattern.CASE_INSENSITIVE);
    private static final Pattern FORMAT=Pattern.compile("(?:^|\\s)format=([\"'])SugarCube\\1(?=\\s|$)");
    private static final Pattern VERSION=Pattern.compile("(?:^|\\s)format-version=([\"'])2\\.37\\.\\d{1,3}\\1(?=\\s|$)");
    private static final Pattern START=Pattern.compile("(?:^|\\s)startnode=([\"'])[1-9]\\d{0,8}\\1(?=\\s|$)");
    private static final Pattern TITLE=Pattern.compile("<title>([^<]{1,500})</title>",Pattern.CASE_INSENSITIVE);
    static boolean filename(String path){return path!=null&&!path.contains("/")&&!path.contains("\\")&&path.toLowerCase(Locale.ROOT).endsWith(".html");}
    static String title(String prefix){
        String head=prefix.substring(0,Math.min(prefix.length(),4096));
        if(!META.matcher(head).find())return null;
        var title=TITLE.matcher(head);if(!title.find())return null;
        var story=STORY.matcher(prefix);
        if(!story.find())return null;
        String attributes=story.group(1);
        return FORMAT.matcher(attributes).find()&&VERSION.matcher(attributes).find()&&START.matcher(attributes).find()?title.group(1):null;
    }
    static boolean assetPath(String path){
        String p=path.toLowerCase(Locale.ROOT);
        return p.matches(".+\\.(?:css|js|mjs|json|png|jpe?g|webp|gif|avif|bmp|svg|ico|mp3|mp4|m4a|ogg|oga|wav|flac|webm|woff2?|ttf|otf|vtt)");
    }
    private TwineExport(){}
}
