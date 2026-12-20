package com.zaksecurity.nfctools;
import android.nfc.cardemulation.HostApduService;
import android.os.Bundle;
import java.util.Arrays;

/** Serves read-only NDEF data only while an explicitly armed foreground test is active. */
public class NdefEmulationService extends HostApduService {
    public static final int MAX_FILE=Type4Protocol.MAX_FILE;
    private static byte[] activeNdef;
    private static final Object LOCK=new Object();
    private static final EmulationTelemetry telemetry=new EmulationTelemetry();
    private final Type4Protocol protocol=new Type4Protocol();
    static void activate(byte[] data,boolean fresh){
        synchronized(LOCK){if(fresh)telemetry.start(data.length);else telemetry.disconnected();activeNdef=Arrays.copyOf(data,data.length);}
    }
    static void deactivate(){synchronized(LOCK){activeNdef=null;telemetry.disconnected();}}
    static boolean active(){synchronized(LOCK){return activeNdef!=null;}}
    static EmulationTelemetry.Snapshot snapshot(){synchronized(LOCK){return telemetry.snapshot();}}
    @Override public byte[] processCommandApdu(byte[] command,Bundle extras){
        synchronized(LOCK){
            byte[] answer=protocol.handle(activeNdef,command);
            if(activeNdef!=null){
                telemetry.command();
                if(protocol.lastSelect)telemetry.selected();
                if(protocol.lastReadStart>=0)telemetry.read(protocol.lastReadStart,protocol.lastReadEnd);
            }
            return answer;
        }
    }
    @Override public void onDeactivated(int reason){synchronized(LOCK){protocol.reset();telemetry.disconnected();}}
}
