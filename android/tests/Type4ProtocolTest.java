package com.zaksecurity.nfctools;
import java.util.Arrays;
public class Type4ProtocolTest {
    static int count;
    static byte[] hex(String s){s=s.replace(" ","");byte[] b=new byte[s.length()/2];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);return b;}
    static void eq(byte[] actual,String expected,String name){if(!Arrays.equals(actual,hex(expected)))throw new AssertionError(name);count++;System.out.println("PASS "+name);}
    public static void main(String[] args){
        Type4Protocol p=new Type4Protocol();byte[] payload=hex("D101055402656E4869"); // text "Hi"
        byte[] select=hex("00A4040007D276000085010100");
        eq(p.handle(null,select),"6985","inactive denied");
        eq(p.handle(payload,hex("00B0000002")),"6986","read requires selection");
        eq(p.handle(payload,select),"9000","select NDEF application");
        eq(p.handle(payload,hex("00A4000C02E103")),"9000","select capability file");
        eq(p.handle(payload,hex("00B000000F")),"000F2000F600F60406E104200000FF9000","capability container and read-only flag");
        eq(p.handle(payload,hex("00A4000C02E104")),"9000","select NDEF file");
        eq(p.handle(payload,hex("00B0000002")),"00099000","NLEN");
        eq(p.handle(payload,hex("00B0000209")),"D101055402656E48699000","exact NDEF bytes");
        eq(p.handle(payload,hex("00D6000001FF")),"6982","write denied");
        eq(p.handle(payload,hex("00B07FFF01")),"6B00","out of range denied");
        eq(p.handle(payload,hex("00A4040007D276")),"6700","truncated APDU denied");
        byte[] next=hex("0102");eq(p.handle(next,hex("00B0000002")),"6986","new active payload requires reselect");
        eq(p.handle(next,select),"9000","reselect new payload");
        eq(p.handle(null,hex("00B0000002")),"6985","deactivation denies reads");
        System.out.println(count+" tests passed");
    }
}
