package com.zaksecurity.nfctools;
import java.util.Arrays;

/** Pure Java NFC Forum Type 4 read-only NDEF application protocol. */
final class Type4Protocol {
    static final int MAX_FILE=8192;
    private static final byte[] AID={(byte)0xD2,0x76,0,0,(byte)0x85,1,1};
    private static final byte[] CC={0,15,0x20,0,(byte)0xF6,0,(byte)0xF6,4,6,(byte)0xE1,4,0x20,0,0,(byte)0xFF};
    private byte[] selectedPayload, currentFile;
    private int selectedFile=0;
    boolean lastSelect=false;
    int lastReadStart=-1,lastReadEnd=-1;
    static byte[] status(int sw){return new byte[]{(byte)(sw>>>8),(byte)sw};}
    static byte[] ok(byte[] data){byte[] out=Arrays.copyOf(data,data.length+2);out[out.length-2]=(byte)0x90;return out;}
    void reset(){selectedPayload=null;selectedFile=0;currentFile=null;}
    byte[] handle(byte[] active,byte[] c){
        lastSelect=false;lastReadStart=-1;lastReadEnd=-1;
        if(active==null){reset();return status(0x6985);}
        if(selectedPayload!=null&&selectedPayload!=active)reset();
        if(c==null||c.length<4)return status(0x6700);
        int cla=c[0]&255,ins=c[1]&255,p1=c[2]&255,p2=c[3]&255;
        if(cla!=0)return status(0x6E00);
        if(ins==0xA4){
            if(c.length<5)return status(0x6700);
            int n=c[4]&255;
            if(c.length<5+n)return status(0x6700);
            byte[] data=Arrays.copyOfRange(c,5,5+n);
            if(p1==4){
                reset();
                if(!Arrays.equals(data,AID))return status(0x6A82);
                if(active.length==0||active.length>MAX_FILE-2)return status(0x6985);
                currentFile=new byte[active.length+2];currentFile[0]=(byte)(active.length>>>8);currentFile[1]=(byte)active.length;
                System.arraycopy(active,0,currentFile,2,active.length);selectedPayload=active;lastSelect=true;return status(0x9000);
            }
            if(p1==0&&selectedPayload!=null&&data.length==2){
                int f=((data[0]&255)<<8)|(data[1]&255);
                if(f==0xE103||f==0xE104){selectedFile=f;return status(0x9000);}
                selectedFile=0;
            }
            return status(0x6A82);
        }
        if(ins==0xB0){
            if(selectedPayload==null||selectedFile==0)return status(0x6986);
            if(c.length!=5)return status(0x6700);
            int offset=p1*256+p2,requested=c[4]&255;if(requested==0)requested=256;
            byte[] source=selectedFile==0xE103?CC:currentFile;
            if(source==null||offset>=source.length)return status(0x6B00);
            int end=Math.min(source.length,offset+requested);
            if(selectedFile==0xE104){lastReadStart=offset;lastReadEnd=end;}
            return ok(Arrays.copyOfRange(source,offset,end));
        }
        if(ins==0xD6)return status(0x6982);
        return status(0x6D00);
    }
}
