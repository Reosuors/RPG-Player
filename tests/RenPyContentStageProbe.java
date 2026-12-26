package pl.padport.app;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.ZipFile;

/** Host-side replay of the app's bounded staging core; it does not launch the supplied program. */
public final class RenPyContentStageProbe {
    public static void main(String[] args)throws Exception {
        if(args.length<6||args.length>7)throw new IllegalArgumentException("layout distribution root-prefix bootstrap bootstrap-sha256 output [trusted-runtime]");
        var engine=args.length==7?RenPyContentImport.TrustedRuntime.valueOf(args[6]):RenPyContentImport.TrustedRuntime.RENPY_8_6_2;
        var layout=RenPyContentImport.Layout.valueOf(args[0]);
        String root=args[2];
        if(!root.isEmpty()&&!root.endsWith("/"))throw new IllegalArgumentException("ZIP root must include trailing slash");
        try(var original=new ZipFile(args[1])){
            List<RenPyContentImport.Entry> entries=new ArrayList<>();
            for(var items=original.entries();items.hasMoreElements();){
                var e=items.nextElement();String name=e.getName();
                if(!e.isDirectory()&&name.startsWith(root))entries.add(new RenPyContentImport.Entry(name.substring(root.length()),e.getSize()));
            }
            var source=new RenPyContentImport.Source(){
                @Override public Collection<RenPyContentImport.Entry> entries(){return entries;}
                @Override public InputStream open(String name)throws IOException{
                    var e=original.getEntry(root+name);if(e==null)throw new IOException("Missing member");return original.getInputStream(e);
                }
            };
            var plan=RenPyContentImport.inspect(source,layout,engine);
            RenPyContentImport.stage(source,layout,engine,Path.of(args[3]),HexFormat.of().parseHex(args[4]),Path.of(args[5]));
            System.out.printf("Staged %d game members (%d bytes uncompressed) for %s%n",plan.game().size(),plan.bytes(),plan.layout());
        }
    }
}
