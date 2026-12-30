package pl.padport.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Collection;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Runtime fixes for PC (NW.js) plugin code that runs in PadPort's browser engines.
 * The JavaScript side is assets/game-compat.js; see "Zgodność gier" in DEVELOPMENT.md.
 */
final class GameCompat {
    static final String ELDERFIELD="welcome-to-elderfield";
    private static final String SNOWMAN_TITLE="Aeterna Nativitatis Noctibus 【Snowman's Miracle】";
    private static final Pattern SNOWMAN_LANGUAGE_FILE=Pattern.compile("languages/(en|es|ita|fr|pt-br|ko)/([\\p{L}\\p{N} _().\\[\\]-]{1,120}\\.json)");
    private static final int MAX_TABLES=1000;
    /** FOSSIL redirects to FOSSILindex.html only if it is the first, enabled plugin. */
    private static final Pattern FOSSIL_FIRST=Pattern.compile(
        "\\$plugins\\s*=\\s*\\[\\s*\\{\\s*\"name\"\\s*:\\s*\"FOSSIL\"\\s*,\\s*\"status\"\\s*:\\s*true");

    private static final Pattern SRD_NW_VERSION = Pattern.compile(
        "(?<![\\w$.])process\\s*\\.\\s*versions\\s*\\[\\s*(['\"])node-webkit\\1\\s*\\](?=\\s*>=)");
    private static final String SRD_GUARDED_VERSION = "((typeof process === 'object' && process && process.versions)"
        + " ? process.versions['node-webkit'] : undefined)";
    private static final String SRD_SUPER_TOOLS = "js/plugins/srd_supertoolsengine.js";
    private static final String DREAMX_OPTIONS = "js/plugins/dreamx_options.js";
    private static final String DKTOOLS = "js/plugins/dktools.js";
    private static final int MAX_PATCH_PLUGIN = 2 * 1024 * 1024;

    private GameCompat(){}

    /** Returns null when a normal asset response (and its real HTTP status) is needed. */
    static byte[] plugin(GameSource source, String path, java.util.function.Function<String,String> shimAsset) {
        if (source == null) return null;
        FolderSaves.Candidate batch=source.autoFolderSaves;
        boolean saveBoot = batch != null && batch.slots().length() > 0
            && ("MZ".equals(source.engine)&&path.equalsIgnoreCase("js/rmmz_scenes.js")
                ||"MV".equals(source.engine)&&path.equalsIgnoreCase("js/rpg_scenes.js"));
        if (!saveBoot && !patchesPlugin(source.engine,path)) return null;
        if (path.equalsIgnoreCase(DKTOOLS) && source.entry("js/plugins/DKTools_Localization.js")==null) return null;
        GameSource.Entry entry=source.entry(path);
        if(entry==null || entry.size()>MAX_PATCH_PLUGIN)return null;
        try{
            String code=new String(source.read(path,MAX_PATCH_PLUGIN),StandardCharsets.UTF_8);
            String fixed=rewritePlugin(path,code,shimAsset);
            if (saveBoot) fixed += "\nwindow.PadPortFolderSaves?.installAuto();\n";
            if(path.equalsIgnoreCase(DKTOOLS)&&isSnowman(source.title,source.engine)) {
                String snowman=shimAsset.apply("snowman-dktools-compat.js");
                if(snowman!=null&&!snowman.isEmpty())fixed+="\n"+snowman+"\n";
            }
            return fixed.equals(code)?null:fixed.getBytes(StandardCharsets.UTF_8);
        }catch(IOException e){return null;}
    }

    static boolean patchesPlugin(String engine,String path) {
        String key=path.toLowerCase(Locale.ROOT);
        return "MV".equals(engine) && (key.equals(SRD_SUPER_TOOLS)||key.equals(DREAMX_OPTIONS))
            || "MZ".equals(engine) && key.equals(DKTOOLS);
    }

    static String rewritePlugin(String path,String code,java.util.function.Function<String,String> shimAsset){
        switch(path.toLowerCase(Locale.ROOT)){
            case SRD_SUPER_TOOLS:
                return SRD_NW_VERSION.matcher(code).replaceAll(java.util.regex.Matcher.quoteReplacement(SRD_GUARDED_VERSION));
            case DKTOOLS:
            case DREAMX_OPTIONS:
                String shim=shimAsset.apply(path.equalsIgnoreCase(DKTOOLS)?"dktools-language-compat.js":"dreamx-options-compat.js");
                return shim==null||shim.isEmpty()?code:code+"\n"+shim+"\n";
            default:return code;
        }
    }

    static String profile(String title,String engine){
        if("MZ".equals(engine)&&title!=null&&"welcome to elderfield".equalsIgnoreCase(title.trim()))return ELDERFIELD;
        return "";
    }

    /** Adds compat fields to window.__PADPORT_CONFIG__. */
    static JSONObject config(JSONObject config,GameSource source) throws Exception {
        String profile=source==null?"":profile(source.title,source.engine);
        config.put("compat",profile);
        FolderSaves.Candidate batch=source==null?null:source.autoFolderSaves;
        if (batch != null && batch.slots().length() > 0) {
            JSONObject saves = batch.toJson();
            if (source != null && source.replaceFolderSaves) saves.put("replace", true);
            config.put("folderSaves", saves);
        }
        if(ELDERFIELD.equals(profile)){
            // Cyclone-Steam and WTE_PluginToggleManager read process.* as soon as require exists.
            config.put("nodeShim",false);
            // LookupTableComparison lists Tables/ only under NW.js; the browser path needs the file names.
            config.put("tables",tables(source));
        }
        if(source!=null&&isSnowman(source.title,source.engine))
            config.put("snowmanLanguageFolders",snowmanLanguageFolders(source.prefix,source.entries.keySet()));
        return config;
    }

    static boolean isSnowman(String title,String engine){return "MZ".equals(engine)&&SNOWMAN_TITLE.equals(title);}

    /** Only names of direct, supported locale dictionaries in the selected index. */
    static JSONObject snowmanLanguageFolders(String prefix,Collection<String> paths) throws Exception {
        Map<String,TreeSet<String>> selected=new TreeMap<>();
        for(String path:paths){
            if(!path.startsWith(prefix))continue;
            var match=SNOWMAN_LANGUAGE_FILE.matcher(path.substring(prefix.length()));
            if(match.matches()){
                var names=selected.computeIfAbsent(match.group(1),ignored->new TreeSet<>());
                if(names.size()<64)names.add(match.group(2));
            }
        }
        JSONObject result=new JSONObject();
        for(var part:selected.entrySet())result.put(part.getKey(),new JSONArray(part.getValue()));
        return result;
    }

    static JSONArray tables(GameSource source){
        JSONArray result=new JSONArray();
        String start=(source.prefix+"Tables/").toLowerCase(Locale.ROOT);
        for(String path:source.entries.keySet()){
            String lower=path.toLowerCase(Locale.ROOT);
            if(!lower.startsWith(start)||!lower.endsWith(".csv"))continue;
            result.put(path.substring(source.prefix.length()));
            if(result.length()>=MAX_TABLES)break;
        }
        return result;
    }

    /**
     * Under NW.js FOSSIL writes FOSSILindex.html (index.html with main.js replaced by
     * plugins/FOSSIL.js) and reloads into it. PadPort cannot write game files, so it
     * serves that page directly; FOSSIL's main mode needs no Node APIs.
     */
    static String fossilEntry(String html,String pluginsHead){
        if(pluginsHead==null||!FOSSIL_FIRST.matcher(pluginsHead).find())return html;
        int at=html.indexOf("js/main.js");
        if(at<0)return html;
        return html.substring(0,at)+"js/plugins/FOSSIL.js"+html.substring(at+"js/main.js".length());
    }

    static String entry(GameSource source,String html){
        if(source==null||source.isRgss()||source.entry("js/plugins/FOSSIL.js")==null)return html;
        try{
            return fossilEntry(html,new String(source.head("js/plugins.js",64*1024),StandardCharsets.UTF_8));
        } catch(IOException e){
            return html;
        }
    }
}
