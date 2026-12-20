package com.zaksecurity.nfctools;
import java.util.Arrays;
import java.util.Collections;
public final class ScanFixTest {
    static int count;
    static void check(boolean ok){if(!ok)throw new AssertionError("Test "+(count+1));count++;}
    static ScanFix fix(long elapsed,float accuracy){return new ScanFix(37.12,-120.14,accuracy,"gps",1700000000000L,elapsed);}
    public static void main(String[] args){
        long scan=50000;
        ScanFix on=fix(scan,5),near=fix(scan-3000,8),after=fix(scan+1500,5),stale=fix(scan-10001,1),late=fix(scan+8001,1),poor=fix(scan,100);
        check(ScanFix.choose(Collections.emptyList(),scan)==null);
        check(ScanFix.choose(Arrays.asList(stale,late),scan)==null);
        check(ScanFix.choose(Arrays.asList(on,near,after),scan)==on);
        check(ScanFix.choose(Arrays.asList(poor,near),scan)==near);
        check(ScanFix.choose(Arrays.asList(after),scan)==after);
        check(ScanFix.choose(Arrays.asList(fix(scan-10000,10)),scan)!=null);
        check(ScanFix.choose(Arrays.asList(fix(scan+8000,10)),scan)!=null);
        check(!new ScanFix(91,0,1,"gps",1,1).valid());
        check(!new ScanFix(0,Double.NaN,1,"gps",1,1).valid());
        check(!new ScanFix(0,0,-1,"gps",1,1).valid());
        check(after.offsetMs(scan)==1500&&near.offsetMs(scan)==-3000);
        System.out.println(count+" scan-location tests passed");
    }
}
