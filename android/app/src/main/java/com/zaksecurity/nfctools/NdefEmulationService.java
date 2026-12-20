package com.zaksecurity.nfctools;
import android.nfc.cardemulation.HostApduService;
import android.os.Bundle;
import java.util.Arrays;

/** Serves read-only NDEF data while a test session is explicitly active.
 * The NFC controller, not this application, supplies the actual RF UID. */
public class NdefEmulationService extends HostApduService {
    public static final int MAX_FILE=Type4Protocol.MAX_FILE;
    private static volatile byte[] activeNdef;
    private final Type4Protocol protocol=new Type4Protocol();
    static void activate(byte[] data){activeNdef=Arrays.copyOf(data,data.length);}
    static void deactivate(){activeNdef=null;}
    @Override public byte[] processCommandApdu(byte[] command,Bundle extras){return protocol.handle(activeNdef,command);}
    @Override public void onDeactivated(int reason){protocol.reset();}
}
