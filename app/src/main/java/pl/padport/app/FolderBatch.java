package pl.padport.app;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.io.IOException;
import java.util.*;

/** Discovers game roots using the authorized parent URI, without writing any indexes or game files. */
final class FolderBatch implements GameCollection.Tree {
    private static final String[] COLUMNS={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE};
    private final Context context;
    private final ContentResolver store;
    private final Uri tree;
    FolderBatch(Context context,Uri tree){this.context=context;this.tree=tree;store=context.getContentResolver();}
    GameCollection.Result discover() throws Exception {return GameCollection.discover(this,DocumentsContract.getTreeDocumentId(tree));}
    public List<GameCollection.Child> list(String id) throws IOException {
        var result=new ArrayList<GameCollection.Child>();
        try(Cursor c=store.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree,id),COLUMNS,null,null,null)){
            if(c==null)throw new IOException(AppLanguage.text(context,R.string.folder_read_error));
            while(c.moveToNext()){
                String child=c.getString(0),name=c.getString(1);
                if(child==null||name==null||name.isBlank()||name.contains("/"))continue;
                result.add(new GameCollection.Child(child,name,DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2)),c.isNull(3)?-1:c.getLong(3)));
                if(result.size()>20000)throw new IOException(AppLanguage.text(context,R.string.batch_limit));
            }
        }
        return result;
    }
    public GameCollection.Hit identify(String id,String label,List<GameCollection.Child> root) throws Exception {
        GameCollection.Child nested=dir(root,"www");
        boolean rootHtml=file(root,"index.html"), legacy=hasLegacyMarker(root);
        boolean twine=root.stream().anyMatch(child->!child.directory()&&TwineExport.filename(child.name()));
        GameCollection.Child gameDir=dir(root,"game");
        boolean desktop=gameDir!=null&&gameDir.name().equals("game")&&root.stream().anyMatch(c->!c.directory()&&GameSource.desktopExe(c.name()));
        if(nested==null&&!rootHtml&&!legacy&&!twine&&!desktop)return null;
        GameSource source=new GameSource(context,tree,id);
        record(source,"",root);
        if(rootHtml||legacy)loadMarkerChildren(source,"",root,rootHtml,legacy);
        if(nested!=null){
            List<GameCollection.Child> files=list(nested.id());
            if(file(files,"index.html")){
                record(source,"www/",files);
                loadMarkerChildren(source,"www/",files,true,false);
            }
        }
        if(desktop)record(source,"game/",list(gameDir.id()));
        if(!legacy&&source.webEngine("")==null&&source.webEngine("www/")==null){
            if(!source.identifyRenPyWeb()&&(!desktop||!source.identifyRenPyDesktop(true))&&(!twine||!source.identifyTwine()))return null;
        }else source.identify();
        String alias=nested!=null&&source.prefix.equals("www/")?new GameSource(context,tree,nested.id()).id:"";
        return new GameCollection.Hit(id,source.id,alias,source.title,source.engine,label);
    }
    private void loadMarkerChildren(GameSource source,String prefix,List<GameCollection.Child> files,boolean web,boolean rgss) throws IOException {
        if(web){
            GameCollection.Child js=dir(files,"js"),data=dir(files,"data");
            if(js!=null)record(source,prefix+"js/",list(js.id()));
            if(data!=null)record(source,prefix+"data/",list(data.id()));
        }else if(rgss){
            GameCollection.Child data=dir(files,"data");
            if(data!=null)record(source,prefix+"Data/",list(data.id()));
        }
    }
    private static void record(GameSource source,String path,List<GameCollection.Child> entries){
        for(var e:entries)if(!e.directory())source.recordEntry(path+e.name(),new GameSource.Entry(e.id(),e.size()));
    }
    private static boolean hasLegacyMarker(List<GameCollection.Child> files){
        if(file(files,"RPG_RT.ldb")&&file(files,"RPG_RT.lmt"))return true;
        // Typical loose XP/VX/Ace layouts require an INI and Data; packaged games have an archive.
        boolean ini=false,archive=false;
        for(var child:files)if(!child.directory()){
            String n=child.name().toLowerCase(Locale.ROOT);if(n.endsWith(".ini"))ini=true;
            for(String ext:RgssGame.ARCHIVES)if(n.endsWith(ext))archive=true;
        }
        return ini&&(archive||dir(files,"data")!=null);
    }
    private static boolean file(List<GameCollection.Child> list,String name){
        for(var child:list)if(!child.directory()&&name.equalsIgnoreCase(child.name()))return true;
        return false;
    }
    private static GameCollection.Child dir(List<GameCollection.Child> list,String name){
        GameCollection.Child found=null;
        for(var child:list)if(child.directory()&&name.equalsIgnoreCase(child.name())){
            if(found!=null)return null;
            found=child;
        }
        return found;
    }
}
