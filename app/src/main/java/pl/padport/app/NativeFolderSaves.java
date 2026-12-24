package pl.padport.app;

import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;

/** Read-only source discovery and stock-format validation for the packaged native engines. */
final class NativeFolderSaves {
    private NativeFolderSaves() {}
    private static final int MAX_FILE=8<<20, MAX_BATCH=32<<20;
    private static final Pattern SLOT=Pattern.compile("(?i)save([0-9]{1,2})\\.(rxdata|rvdata|rvdata2|lsd)");
    private static final Set<String> DIRS=Set.of("save","saves",".save",".saves");
    enum Engine {
        XP("rxdata",false,4), VX("rvdata",false,16), ACE("rvdata2",true,16), CLASSIC("lsd",true,15);
        final String ext;final boolean pad;final int limit;
        Engine(String ext,boolean pad,int limit){this.ext=ext;this.pad=pad;this.limit=limit;}
        String filename(int id){return String.format(Locale.ROOT,pad?"Save%02d.%s":"Save%d.%s",id,ext);}
    }
    record ImportResult(int found,int added,int skipped){}
    private record Entry(String id,String name,String type,long size){}
    static Engine engine(GameSource source){return source.isClassic()?Engine.CLASSIC:switch(source.rgssVersion()){
        case 1->Engine.XP;case 2->Engine.VX;case 3->Engine.ACE;default->null;};}
    static int slot(Engine engine,String path){
        if(engine==null||path==null)return 0;
        String[] parts=path.split("/",-1);
        if(parts.length>2||(parts.length==2&&!DIRS.contains(parts[0].toLowerCase(Locale.ROOT))))return 0;
        var m=SLOT.matcher(parts[parts.length-1]);if(!m.matches()||!engine.ext.equalsIgnoreCase(m.group(2)))return 0;
        int id=Integer.parseInt(m.group(1));return id>0&&id<=99?id:0;
    }
    static boolean stockSlot(String path){for(Engine e:Engine.values())if(slot(e,path)>0)return true;return false;}
    private static List<Entry> children(GameSource source,String parent)throws IOException{
        List<Entry> result=new ArrayList<>();
        String[] cols={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE};
        try(Cursor c=source.context.getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(source.tree,parent),cols,null,null,null)){
            if(c==null)throw new IOException("Cannot read source save directory");
            for(int i=0;c.moveToNext();i++){
                if(i>=4096)throw new IOException("Source folder limit");
                result.add(new Entry(c.getString(0),c.getString(1),c.getString(2),c.isNull(3)?-1:c.getLong(3)));
            }
        }
        return result;
    }
    private static void identify(Engine e,Entry f,Map<Integer,Entry> candidates,Set<Integer> ambiguous){
        if(f.name()==null||f.name().contains("/")||f.name().contains("\\")||DocumentsContract.Document.MIME_TYPE_DIR.equals(f.type()))return;
        int id=slot(e,f.name());if(id<=0||id>e.limit)return;
        if(candidates.putIfAbsent(id,f)!=null)ambiguous.add(id);
    }
    static ImportResult run(GameSource source,File game,File saves)throws IOException{
        Engine e=engine(source);if(e==null)return new ImportResult(0,0,0);
        var candidates=new TreeMap<Integer,Entry>();var ambiguous=new HashSet<Integer>();
        var root=children(source,source.rootDocumentId);var visited=new HashSet<String>();
        visited.add(source.rootDocumentId);
        for(var entry:root){
            identify(e,entry,candidates,ambiguous);
            if(entry.name()!=null&&DocumentsContract.Document.MIME_TYPE_DIR.equals(entry.type())&&DIRS.contains(entry.name().toLowerCase(Locale.ROOT))&&visited.add(entry.id()))
                for(var candidate:children(source,entry.id()))identify(e,candidate,candidates,ambiguous);
        }
        if(candidates.isEmpty())return new ImportResult(0,0,0);
        File dest=e==Engine.CLASSIC?saves:game;File[] protectedRoots=e==Engine.CLASSIC?new File[]{saves}:new File[]{game,saves};
        int added=0,remaining=MAX_BATCH;
        for(var pair:candidates.entrySet()){
            int id=pair.getKey();Entry file=pair.getValue();
            if(ambiguous.contains(id)||file.size()>MAX_FILE||file.size()>remaining||occupied(e,id,protectedRoots))continue;
            Uri uri=DocumentsContract.buildDocumentUriUsingTree(source.tree,file.id());
            try(InputStream in=source.context.getContentResolver().openInputStream(uri)){
                if(in==null)continue;
                byte[] raw=GameSource.readBounded(in,Math.min(MAX_FILE,remaining));remaining-=raw.length;
                if(valid(e,raw,map->source.entry(String.format(Locale.ROOT,"Map%04d.lmu",map))!=null)
                    &&!occupied(e,id,protectedRoots)&&install(dest,e.filename(id),raw))added++;
            }catch(IOException|RuntimeException ignored){/* Unreadable or invalid individual slots are untouched. */}
        }
        return new ImportResult(candidates.size(),added,candidates.size()-added);
    }
    record Manual(Map<Integer,byte[]> slots,int found){int rejected(){return found-slots.size();}}
    static Manual manual(GameSource source,List<SaveSourcePicker.Entry> entries){
        Engine e=engine(source);if(e==null)return new Manual(Map.of(),0);
        var candidates=new TreeMap<Integer,SaveSourcePicker.Entry>();var ambiguous=new HashSet<Integer>();
        for(var entry:entries){
            int id=slot(e,entry.name());if(id<=0||id>e.limit)continue;
            if(candidates.putIfAbsent(id,entry)!=null)ambiguous.add(id);
        }
        var checked=new LinkedHashMap<Integer,byte[]>();int remaining=MAX_BATCH;
        for(var pair:candidates.entrySet()){
            if(remaining<=0||ambiguous.contains(pair.getKey()))continue;
            try{
                byte[] raw=SaveSourcePicker.read(source.context.getContentResolver(),pair.getValue(),Math.min(MAX_FILE,remaining));
                remaining-=raw.length;
                if(valid(e,raw,map->source.entry(String.format(Locale.ROOT,"Map%04d.lmu",map))!=null))checked.put(pair.getKey(),raw);
            }catch(IOException ignored){ }
        }
        return new Manual(Collections.unmodifiableMap(checked),candidates.size());
    }
    static ImportResult commit(Engine e,Manual batch,File game,File saves)throws IOException{
        File dest=e==Engine.CLASSIC?saves:game;File[] protectedRoots=e==Engine.CLASSIC?new File[]{saves}:new File[]{game,saves};
        int added=0;
        for(var pair:batch.slots().entrySet()){
            int id=pair.getKey();
            if(!occupied(e,id,protectedRoots)&&install(dest,e.filename(id),pair.getValue()))added++;
        }
        return new ImportResult(batch.found(),added,batch.found()-added);
    }
    static boolean occupied(Engine e,int id,File... roots){
        for(File root:roots){
            File[] children=root.listFiles();if(children==null)return true;
            for(File f:children){
                if(slot(e,f.getName())==id||backupSlot(e,f.getName())==id)return true;
                if(f.isDirectory()&&DIRS.contains(f.getName().toLowerCase(Locale.ROOT))){
                    File[] nested=f.listFiles();if(nested==null)return true;
                    for(File sf:nested)if(slot(e,sf.getName())==id||backupSlot(e,sf.getName())==id)return true;
                }
            }
        }
        return false;
    }
    private static int backupSlot(Engine e,String name){
        String n=name.toLowerCase(Locale.ROOT);
        for(String suffix:List.of(".bak",".backup","~"))if(n.endsWith(suffix))return slot(e,n.substring(0,n.length()-suffix.length()));
        return 0;
    }
    static boolean install(File folder,String filename,byte[] raw)throws IOException{
        // A hard link publishes a fully written file atomically and never replaces a live slot.
        // On a file system that cannot do this, fail closed rather than use overwrite-prone rename.
        Path dest=folder.toPath().resolve(filename),tmp=Files.createTempFile(folder.toPath(),".save-import-",".part");
        try{
            try(FileOutputStream data=new FileOutputStream(tmp.toFile())){data.write(raw);data.getFD().sync();}
            try{Files.createLink(dest,tmp);return true;}catch(FileAlreadyExistsException conflict){return false;}
        }finally{Files.deleteIfExists(tmp);}
    }
    static boolean valid(Engine e,byte[] raw,IntPredicate hasMap){
        if(raw==null||raw.length==0||raw.length>MAX_FILE)return false;
        try{
            Reader r=new Reader(raw);
            if(e==Engine.CLASSIC)return r.lcf(hasMap);
            if(e==Engine.ACE){
                if(r.dump().tag!='{')return false;
                Value contents=r.dumpWithKeys();
                return contents.tag=='{'&&contents.keys.entrySet().containsAll(Map.of("system","Game_System","party","Game_Party",
                    "map","Game_Map","player","Game_Player","actors","Game_Actors").entrySet())&&r.end();
            }
            if(r.dump().tag!='['||r.dump().tag!='i')return false;
            if(e==Engine.VX){for(int i=0;i<2;i++){Value v=r.dump();if(v.tag!='0'&&!v.object.equals(i==0?"RPG::BGM":"RPG::BGS"))return false;}}
            if(!r.dump().object.equals("Game_System"))return false;
            List<String> classes=(e==Engine.XP?List.of("Game_Switches","Game_Variables","Game_SelfSwitches","Game_Screen","Game_Actors","Game_Party","Game_Troop","Game_Map","Game_Player"):
                List.of("Game_Message","Game_Switches","Game_Variables","Game_SelfSwitches","Game_Actors","Game_Party","Game_Troop","Game_Map","Game_Player"));
            for(String c:classes)if(!r.dump().object.equals(c))return false;
            return r.end();
        }catch(IOException|ArithmeticException invalid){return false;}
    }
    private record Value(int tag,String object,Map<String,String> keys){Value(int t){this(t,"",Map.of());}}
    private static final class Reader {
        private static final Set<String> TYPES=Set.of("Game_System","Game_Timer","Game_Message","Game_Switches","Game_Variables","Game_SelfSwitches","Game_Actors","Game_Actor","Game_Party","Game_Troop","Game_Map","Game_Player","Game_Follower","Game_Followers","Game_Event","Game_Interpreter","Game_CommonEvent","Game_Vehicle","Game_Screen","Game_Picture","Game_Pictures","Game_Enemy","Game_BaseItem","Game_Action","Game_ActionResult","RPG::AudioFile","RPG::BGM","RPG::BGS","RPG::ME","RPG::SE","RPG::MoveRoute","RPG::MoveCommand","RPG::Event","RPG::Event::Page","RPG::Event::Page::Condition","RPG::Event::Page::Graphic","RPG::EventCommand","RPG::Map","RPG::Tileset","RPG::CommonEvent");
        private final byte[] data;private int at,nodes,objects;private final List<String> symbols=new ArrayList<>();
        Reader(byte[] data){this.data=data;}
        boolean end(){return at==data.length;}
        int u()throws IOException{if(at>=data.length)throw new EOFException();return data[at++]&255;}
        void require(boolean ok)throws IOException{if(!ok)throw new IOException("Invalid save structure");}
        void skip(int n)throws IOException{require(n>=0&&n<=data.length-at);at+=n;}
        String text(int count)throws IOException{int start=at;skip(count);return new String(data,start,count,StandardCharsets.UTF_8);}
        int lcfInt()throws IOException{long v=0;for(int i=0;i<5;i++){int b=u();v=v*128+(b&127);require(v<=Integer.MAX_VALUE);if((b&128)==0)return (int)v;}throw new IOException("LCF range");}
        boolean lcf(IntPredicate hasMap)throws IOException{
            require(lcfInt()==11&&text(11).equals("LcfSaveData"));
            boolean system=false;int map=0,prev=0;
            for(int fields=0;fields<150&&!end();fields++){
                int tag=lcfInt();if(tag==0)break;
                int len=lcfInt();require(len>=0&&len<=data.length-at&&tag>prev);prev=tag;
                if(tag==0x65)system=len>0;
                if(tag==0x68){int stop=at+len;
                    while(at<stop){int field=lcfInt();if(field==0){require(at==stop);break;}
                        int n=lcfInt();require(n<=stop-at);int next=at+n;
                        if(field==0x0b){require(map==0&&n>0);map=lcfInt();require(at==next);}else skip(n);
                    }
                    require(at==stop);
                }else skip(len);
            }
            return end()&&system&&map>0&&map<=9999&&hasMap.test(map);
        }
        int number()throws IOException{
            int n=(byte)u();if(n==0)return 0;if(n>4)return n-5;if(n< -4)return n+5;
            int v=n<0?-1:0;for(int i=0;i<Math.abs(n);i++)v=(v&~(255<<(i*8)))|(u()<<(i*8));return v;
        }
        int count(int max)throws IOException{int n=number();require(n>=0&&n<=max);return n;}
        Value dump()throws IOException{require(u()==4&&u()==8);symbols.clear();objects=0;return value(0,false);}
        String symbol(int tag)throws IOException{
            if(tag==';'){int i=count(20000);require(i<symbols.size());return symbols.get(i);}
            require(tag==':'&&symbols.size()<20000);String s=text(count(256));symbols.add(s);return s;
        }
        Value value(int depth,boolean capture)throws IOException{
            require(depth<65&&++nodes<800000);int tag=u();
            switch(tag){
                case '0','T','F' -> { }
                case 'i' -> number();
                case ':',';' -> {return new Value(tag,symbol(tag),Map.of());}
                case '@' -> {require(count(800000)<objects);}
                case '"','f' -> {objects++;skip(count(tag=='f'?96:MAX_FILE));}
                case 'l' -> {objects++;int sign=u();require(sign=='+'||sign=='-');skip(count(1024)*2);}
                case '[' -> {objects++;int n=count(200000);for(int i=0;i<n;i++)value(depth+1,false);}
                case '{','}' -> {
                    objects++;int n=count(200000);Map<String,String> keys=capture?new HashMap<>():Map.of();
                    for(int i=0;i<n;i++){
                        Value key=value(depth+1,false), item=value(depth+1,false);
                        if(capture&&(key.tag==':'||key.tag==';')) require(keys.put(key.object,item.object)==null);
                    }
                    if(tag=='}')value(depth+1,false);
                    return new Value(tag,"",keys);
                }
                case 'I' -> {
                    Value v=value(depth+1,capture);int n=count(128);
                    for(int i=0;i<n;i++){String name=symbol(u());require(name.equals("E")||name.equals("encoding")||name.startsWith("@"));value(depth+1,false);}
                    return v;
                }
                case 'o' -> {
                    objects++;String cls=symbol(u());require(TYPES.contains(cls));int n=count(256);
                    for(int i=0;i<n;i++){require(symbol(u()).startsWith("@"));value(depth+1,false);}
                    return new Value(tag,cls,Map.of());
                }
                case 'u' -> {
                    objects++;String cls=symbol(u());int n=count(MAX_FILE);
                    if(cls.equals("Rect"))require(n==16);else if(cls.equals("Color")||cls.equals("Tone"))require(n==32);
                    else if(cls.equals("Table")){
                        require(n>=20&&n<=data.length-at);int dim=le32(at),x=le32(at+4),y=le32(at+8),z=le32(at+12),cells=le32(at+16);
                        require(dim>=1&&dim<=3&&x>=0&&x<=65536&&y>0&&y<=65536&&z>0&&z<=65536&&cells>=0&&(long)x*y*z==cells&&20L+cells*2L==n);
                    }else throw new IOException("Unknown native save class");
                    skip(n);
                }
                default -> throw new IOException("Unsupported save record");
            }
            return new Value(tag);
        }
        int le32(int i){return (data[i]&255)|((data[i+1]&255)<<8)|((data[i+2]&255)<<16)|((data[i+3]&255)<<24);}
        Value dumpWithKeys()throws IOException{require(u()==4&&u()==8);symbols.clear();objects=0;return value(0,true);}
    }
}
