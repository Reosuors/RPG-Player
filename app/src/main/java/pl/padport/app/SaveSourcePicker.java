package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;

/** Android picker for existing backups, selected stock slot files (and their index), or a save folder. */
final class SaveSourcePicker {
    private SaveSourcePicker(){}
    static final int FILES=243,FOLDER=244,SOURCE=245;
    record Entry(String name,Uri uri,long size){}
    static void show(Activity a,int backup,String extension){
        if(extension==null){open(a,backup,false,false);return;}
        String[] choices={a.getString(R.string.save_pick_files,extension),a.getString(R.string.save_pick_folder),a.getString(R.string.save_pick_backup)};
        new AlertDialog.Builder(a).setTitle(R.string.import_saves).setItems(choices,(d,i)->{
            if(i==0)open(a,FILES,false,true);
            else if(i==1)open(a,FOLDER,true,false);
            else open(a,backup,false,false);
        }).setNegativeButton(R.string.cancel,null).show();
    }
    static void open(Activity a,int code,boolean dir,boolean multi){
        Intent i=new Intent(dir?Intent.ACTION_OPEN_DOCUMENT_TREE:Intent.ACTION_OPEN_DOCUMENT);
        if(!dir)i.setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multi);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{a.startActivityForResult(i,code);}
        catch(android.content.ActivityNotFoundException missing){android.widget.Toast.makeText(a,R.string.file_access_error,android.widget.Toast.LENGTH_LONG).show();}
    }
    static List<Entry> entries(ContentResolver resolver,Intent data,boolean folder)throws IOException{
        if(data==null)throw new IOException("No save selection");
        List<Entry> out=new ArrayList<>();
        if(folder){
            Uri tree=data.getData();if(tree==null)throw new IOException("No folder selected");
            String root=DocumentsContract.getTreeDocumentId(tree);
            String[] fields={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE};
            try(Cursor c=resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree,root),fields,null,null,null)){
                if(c==null)throw new IOException("Unreadable save folder");
                for(int n=0;c.moveToNext();n++){
                    if(n>=4096)throw new IOException("Folder contains too many entries");
                    String name=c.getString(1);
                    if(validName(name)&&!DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2)))
                        out.add(new Entry(name,DocumentsContract.buildDocumentUriUsingTree(tree,c.getString(0)),c.isNull(3)?-1:c.getLong(3)));
                }
            }
        }else{
            var uris=new LinkedHashSet<Uri>();if(data.getData()!=null)uris.add(data.getData());
            var clip=data.getClipData();if(clip!=null){
                if(clip.getItemCount()>105)throw new IOException("Too many selected files");
                for(int i=0;i<clip.getItemCount();i++)if(clip.getItemAt(i).getUri()!=null)uris.add(clip.getItemAt(i).getUri());
            }
            for(Uri uri:uris){
                if(!"content".equals(uri.getScheme()))continue;
                try(Cursor c=resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
                    if(c!=null&&c.moveToFirst()&&validName(c.getString(0)))out.add(new Entry(c.getString(0),uri,c.isNull(1)?-1:c.getLong(1)));
                }
            }
        }
        return out;
    }
    private static boolean validName(String name){return name!=null&&name.length()<=128&&!name.contains("/")&&!name.contains("\\");}
    static byte[] read(ContentResolver resolver,Entry entry,int limit)throws IOException{
        if(entry==null||entry.size()>limit)throw new IOException("Invalid save size");
        try(InputStream in=resolver.openInputStream(entry.uri())){
            if(in==null)throw new IOException("Unreadable save");return GameSource.readBounded(in,limit);
        }
    }
    static void confirm(Activity a,int ready,int rejected,Runnable commit){confirm(a,ready,rejected,R.string.save_pick_confirm,commit);}
    static void confirmNative(Activity a,int ready,int rejected,Runnable commit){confirm(a,ready,rejected,R.string.save_pick_confirm_native,commit);}
    private static void confirm(Activity a,int ready,int rejected,int confirm,Runnable commit){
        if(a.isFinishing()||a.isDestroyed())return;
        new AlertDialog.Builder(a).setTitle(R.string.import_saves).setMessage(ready>0?
            a.getString(confirm,ready,rejected):a.getString(R.string.save_pick_no_match,rejected))
            .setNegativeButton(R.string.close,null).setPositiveButton(ready>0?R.string.restore:R.string.ok,(d,n)->{if(ready>0)commit.run();}).show();
    }
}
