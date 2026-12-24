package pl.padport.app;

import java.util.*;

/** Bounded, shallow-at-each-step walk of a picker folder. Stops at verified game roots. */
final class GameCollection {
    static final int MAX_FOLDERS=400,MAX_DEPTH=5,MAX_GAMES=64;
    record Child(String id,String name,boolean directory,long size){}
    record Hit(String document,String id,String alias,String title,String engine,String label){}
    record Result(List<Hit> hits,boolean limited,int unreadable){}
    private record Work(String id,String label,int depth){}
    interface Tree {
        List<Child> list(String id) throws Exception;
        Hit identify(String id,String label,List<Child> children) throws Exception;
    }
    private GameCollection(){}
    static Result discover(Tree tree,String root) throws Exception {
        ArrayDeque<Work> visit=new ArrayDeque<>();visit.add(new Work(root,"",0));
        Set<String> known=new HashSet<>();known.add(root);
        List<Hit> hits=new ArrayList<>();boolean limited=false;int scanned=0,unreadable=0;
        while(!visit.isEmpty()){
            if(scanned==MAX_FOLDERS||hits.size()==MAX_GAMES){limited=true;break;}
            Work work=visit.remove();scanned++;
            List<Child> children;
            try{children=tree.list(work.id());}catch(Exception failed){if(work.depth()==0)throw failed;unreadable++;continue;}
            try{
                Hit hit=tree.identify(work.id(),work.label(),children);
                if(hit!=null){hits.add(hit);continue;}
            }catch(Exception invalid){unreadable++;}
            List<Child> folders=new ArrayList<>();
            for(Child child:children)if(child.directory()&&!child.name().isBlank()&&!known.contains(child.id()))folders.add(child);
            folders.sort(Comparator.comparing(Child::name,String.CASE_INSENSITIVE_ORDER).thenComparing(Child::id));
            for(Child child:folders){
                if(work.depth()==MAX_DEPTH||known.size()>=MAX_FOLDERS){limited=true;break;}
                if(!known.add(child.id()))continue;
                String label=work.label().isEmpty()?child.name():work.label()+" / "+child.name();
                visit.add(new Work(child.id(),label,work.depth()+1));
            }
        }
        return new Result(List.copyOf(hits),limited,unreadable);
    }
    static boolean contains(Set<String> library,Hit hit){
        return library.contains(hit.id())||(!hit.alias().isEmpty()&&library.contains(hit.alias()));
    }
}
