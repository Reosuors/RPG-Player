package pl.padport.app;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Recognizes a local, extracted Ren'Py Web/HTML5 export, not desktop source or Android installers. */
final class RenPyWebExport {
    static final String ENGINE="Ren'Py Web";
    static final int HTML_LIMIT=512*1024;
    static final long ZIP_LIMIT=128L*1024*1024;
    private static final List<String> ROOT=List.of("index.html","renpy-pre.js","renpy.js","renpy.wasm","renpy.data","game.zip");
    private static final Pattern ZIP=Pattern.compile("window\\.gameZipURL\\s*=\\s*(['\"])game\\.zip\\1");
    private static final Pattern TITLE=Pattern.compile("<title>([^<]{1,500})</title>",Pattern.CASE_INSENSITIVE);
    static boolean hasFiles(Predicate<String> exists){return ROOT.stream().allMatch(exists);}
    static String title(String html){
        String compact=html.toLowerCase(Locale.ROOT);
        if(!compact.contains("id=\"canvas\"")||!compact.contains("src=\"renpy-pre.js\"")||!compact.contains("src=\"renpy.js\""))return null;
        if(!ZIP.matcher(html).find())return null;
        var name=TITLE.matcher(html);return name.find()?name.group(1):ENGINE;
    }
    static boolean wasm(byte[] bytes){return bytes.length==4&&bytes[0]==0&&bytes[1]=='a'&&bytes[2]=='s'&&bytes[3]=='m';}
    static boolean zip(byte[] bytes){return bytes.length==4&&bytes[0]=='P'&&bytes[1]=='K'&&bytes[2]==3&&bytes[3]==4;}
    static boolean assetPath(String path){
        return "game.zip".equals(path)||"renpy.data".equals(path)||"renpy.wasm".equals(path)||
            (path.startsWith("game/")&&path.toLowerCase(Locale.ROOT).endsWith(".opus"))||TwineExport.assetPath(path);
    }
    private RenPyWebExport(){}
}
