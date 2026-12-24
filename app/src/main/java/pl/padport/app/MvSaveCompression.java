package pl.padport.app;

import java.io.IOException;
import java.util.Arrays;

/** Bounded reader for MV's LZ-string Base64 representation. Used only to validate local save copies. */
final class MvSaveCompression {
    private static final String DIGITS="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    private static final int MAX_CODES=400_000;
    private MvSaveCompression(){}
    static String decode(String encoded,int maxOutput) throws IOException {
        if(encoded==null||encoded.isEmpty()||!encoded.matches("[A-Za-z0-9+/]+={0,3}"))throw broken();
        var bits=new Bits(encoded);
        int first=bits.read(2);
        if(first==2)return "";
        if(first>1)throw broken();
        char initial=(char)bits.read(first==0?8:16);
        // Each dictionary entry points to a shorter prefix, plus one UTF-16 code unit.
        // It never stores an entire decompressed word per entry.
        int[] prefix=new int[256], length=new int[256];
        char[] last=new char[256], head=new char[256];
        char[] word=new char[Math.min(256,maxOutput)];
        var result=new StringBuilder();
        if(maxOutput<=0)throw broken();
        prefix[3]=-1;length[3]=1;last[3]=head[3]=initial;result.append(initial);
        int count=4, width=3, remaining=4, prev=3;
        while(true){
            int code=bits.read(width);
            if(code==2)return result.toString();
            if(count+2>MAX_CODES)throw broken();
            if(count+2>prefix.length){
                int size=Math.min(MAX_CODES,prefix.length*2);
                prefix=Arrays.copyOf(prefix,size);length=Arrays.copyOf(length,size);
                last=Arrays.copyOf(last,size);head=Arrays.copyOf(head,size);
            }
            if(code==0||code==1){
                char value=(char)bits.read(code==0?8:16);
                code=count++;prefix[code]=-1;length[code]=1;last[code]=head[code]=value;
                if(--remaining==0){remaining=1<<width;width++;}
            }
            if(code<3||code>count)throw broken();
            boolean repeat=code==count;
            int from=repeat?prev:code, units=length[from]+(repeat?1:0);
            if(units>maxOutput-result.length())throw broken();
            if(units>word.length)word=new char[Math.min(maxOutput,Math.max(units,word.length*2))];
            int end=length[from];if(repeat)word[end]=head[prev];
            for(int entry=from;entry>=0;entry=prefix[entry])word[--end]=last[entry];
            result.append(word,0,units);
            prefix[count]=prev;length[count]=length[prev]+1;last[count]=head[from];head[count]=head[prev];count++;
            if(--remaining==0){remaining=1<<width;width++;}
            prev=code;
        }
    }
    private static IOException broken(){return new IOException("Invalid MV save compression");}
    private static final class Bits {
        final String encoded;int offset,mask,value;
        Bits(String encoded){this.encoded=encoded;}
        int read(int n) throws IOException {
            int out=0;
            for(int i=0;i<n;i++){
                if(mask==0){
                    if(offset>=encoded.length()||(value=DIGITS.indexOf(encoded.charAt(offset++)))<0)throw broken();
                    mask=32;
                }
                if((value&mask)!=0)out|=1<<i;
                mask>>=1;
            }
            return out;
        }
    }
}
