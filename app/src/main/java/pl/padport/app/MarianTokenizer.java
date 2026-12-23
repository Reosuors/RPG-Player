package pl.padport.app;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;

/** Fixed Unigram/Metaspace tokenizer for the pinned English-to-Arabic model only. */
final class MarianTokenizer {
    static final int STOP=0, UNKNOWN=1, ARABIC=4, PAD=62801, VOCAB=62802;
    private static final class Node {
        Map<Character,Node> children;
        int id=-1;
        Node child(char ch,boolean create){
            if(children==null){if(!create)return null;children=new HashMap<>();}
            return create?children.computeIfAbsent(ch,k->new Node()):children.get(ch);
        }
    }
    private final String[] piece=new String[VOCAB];
    private final float[] weight=new float[VOCAB];
    private final Node root=new Node();
    private float unknownWeight;
    MarianTokenizer(File file) throws IOException,JSONException {
        if(file.length()<=0||file.length()>5000000)throw new IOException("Tokenizer size changed");
        JSONObject model=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8)).getJSONObject("model");
        JSONArray vocab=model.getJSONArray("vocab");
        if(!"Unigram".equals(model.getString("type"))||vocab.length()!=VOCAB||model.getInt("unk_id")!=UNKNOWN)throw new IOException("Tokenizer schema changed");
        float min=0;
        for(int i=0;i<VOCAB;i++){
            JSONArray row=vocab.getJSONArray(i);String token=row.getString(0);float score=(float)row.getDouble(1);
            if(token.isEmpty()||token.length()>140||!Float.isFinite(score))throw new IOException("Bad vocabulary entry");
            piece[i]=token;weight[i]=score;min=Math.min(min,score);
            Node node=root;for(int j=0;j<token.length();j++)node=node.child(token.charAt(j),true);node.id=i;
        }
        if(!"</s>".equals(piece[STOP])||!"<unk>".equals(piece[UNKNOWN])||!">>ara<<".equals(piece[ARABIC])||!"<pad>".equals(piece[PAD]))throw new IOException("Tokenizer IDs changed");
        unknownWeight=min-10;
    }
    long[] encode(String value,boolean targetArabic){
        if(value==null||value.length()>360||value.trim().isEmpty())return new long[0];
        String normalized="▁"+value.trim().replaceAll("\\s+"," ").replace(' ','▁');
        int n=normalized.length();double[] best=new double[n+1];int[] from=new int[n+1], ids=new int[n+1];
        Arrays.fill(best,Double.NEGATIVE_INFINITY);best[0]=0;
        for(int i=0;i<n;i++){
            if(!Double.isFinite(best[i]))continue;
            int next=i+Character.charCount(normalized.codePointAt(i));
            if(best[i]+unknownWeight>best[next]){best[next]=best[i]+unknownWeight;from[next]=i;ids[next]=UNKNOWN;}
            Node node=root;
            for(int j=i;j<n;j++){
                node=node.child(normalized.charAt(j),false);if(node==null)break;
                int id=node.id;
                if(id<0||id==STOP||id==UNKNOWN||id==PAD||piece[id].startsWith(">>"))continue;
                double score=best[i]+weight[id];
                if(score>best[j+1]){best[j+1]=score;from[j+1]=i;ids[j+1]=id;}
            }
        }
        ArrayList<Integer> back=new ArrayList<>();int last=-1;
        for(int i=n;i>0;i=from[i]){int id=ids[i];if(id!=UNKNOWN||last!=UNKNOWN)back.add(id);last=id;}
        if(back.size()>160)return new long[0];
        long[] output=new long[back.size()+1+(targetArabic?1:0)];int position=0;
        if(targetArabic)output[position++]=ARABIC;
        for(int i=back.size()-1;i>=0;i--)output[position++]=back.get(i);
        output[position]=STOP;return output;
    }
    String decode(int[] tokens,int count){
        StringBuilder text=new StringBuilder();
        for(int i=0;i<count;i++){
            int id=tokens[i];if(id<=0||id>=VOCAB||id==PAD||piece[id].startsWith(">>"))continue;
            text.append(piece[id]);
        }
        return text.toString().replace('▁',' ').trim();
    }
}
