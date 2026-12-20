package com.zaksecurity.nfctools;
import java.util.BitSet;

/** Only counts reads, never stores or logs UID, APDU contents, or payload values. */
final class EmulationTelemetry {
    private final BitSet covered=new BitSet();
    private int length, commands, selections, completed, disconnects, readBytes;
    private boolean selected, counted;
    void start(int size){length=size;commands=selections=completed=disconnects=readBytes=0;selected=false;counted=false;covered.clear();}
    void command(){commands++;}
    void selected(){selections++;selected=true;counted=false;covered.clear();}
    void read(int start,int end){
        if(!selected)return;
        // Type 4 NDEF file starts with a two-byte NLEN header.
        int a=Math.max(0,start-2), b=Math.min(length,end-2);
        if(b>a){covered.set(a,b);readBytes+=b-a;}
        if(!counted&&length>0&&covered.cardinality()==length){completed++;counted=true;}
    }
    void disconnected(){if(selected)disconnects++;selected=false;covered.clear();counted=false;}
    Snapshot snapshot(){return new Snapshot(length,commands,selections,completed,disconnects,readBytes,covered.cardinality(),selected);}
    static final class Snapshot {
        final int length,commands,selections,completed,disconnects,readBytes,uniqueBytes;
        final boolean selected;
        Snapshot(int l,int c,int s,int f,int d,int r,int u,boolean a){length=l;commands=c;selections=s;completed=f;disconnects=d;readBytes=r;uniqueBytes=u;selected=a;}
    }
}
