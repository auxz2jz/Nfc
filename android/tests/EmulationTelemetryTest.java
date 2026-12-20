package com.zaksecurity.nfctools;
public class EmulationTelemetryTest {
    static int passed;
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);passed++;System.out.println("PASS "+label);}
    public static void main(String[] args){
        EmulationTelemetry t=new EmulationTelemetry();t.start(9);
        Type4Protocol p=new Type4Protocol();byte[] data=Type4ProtocolTest.hex("D101055402656E4869");
        send(p,t,data,"00A4040007D276000085010100");
        check(t.snapshot().selections==1&&t.snapshot().completed==0,"application selection is not complete read");
        send(p,t,data,"00A4000C02E103");send(p,t,data,"00B000000F");
        check(t.snapshot().uniqueBytes==0,"capability container is not payload");
        send(p,t,data,"00A4000C02E104");send(p,t,data,"00B0000002");
        check(t.snapshot().uniqueBytes==0,"NLEN is not payload");
        send(p,t,data,"00B0000204");
        check(t.snapshot().uniqueBytes==4&&t.snapshot().completed==0,"partial payload not complete");
        send(p,t,data,"00B0000204");
        check(t.snapshot().uniqueBytes==4&&t.snapshot().completed==0,"repeated range not double counted");
        send(p,t,data,"00B0000605");
        check(t.snapshot().completed==1&&t.snapshot().uniqueBytes==9,"entire payload read in chunks counted");
        send(p,t,data,"00B0000209");
        check(t.snapshot().completed==1,"same reader repeat does not inflate completed count");
        t.disconnected();
        check(t.snapshot().disconnects==1&&!t.snapshot().selected&&t.snapshot().completed==1,"pause/disconnect preserves completed count");
        p.reset();send(p,t,data,"00A4040007D276000085010100");send(p,t,data,"00A4000C02E104");send(p,t,data,"00B0000209");
        check(t.snapshot().completed==2,"second reader completes separately");
        t.start(5);check(t.snapshot().completed==0&&t.snapshot().length==5&&t.snapshot().commands==0,"new session resets counters");
        System.out.println(passed+" telemetry tests passed");
    }
    static void send(Type4Protocol p,EmulationTelemetry t,byte[] payload,String cmd){
        p.handle(payload,Type4ProtocolTest.hex(cmd));t.command();
        if(p.lastSelect)t.selected();
        if(p.lastReadStart>=0)t.read(p.lastReadStart,p.lastReadEnd);
    }
}
