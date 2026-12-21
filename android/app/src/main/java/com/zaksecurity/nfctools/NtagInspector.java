package com.zaksecurity.nfctools;
import android.nfc.Tag;
import android.nfc.tech.NfcA;
import org.json.JSONObject;
import java.io.IOException;
import java.util.Arrays;

/** Restricted inspector and personal test-tag settings; no protected memory dumps or password recovery. */
final class NtagInspector {
    static final class Info {
        NtagProfile profile;
        NtagProfile.Config config;
        Integer count;
        String staticLocks,dynamicLocks,capabilityContainer;
        String status="Chip settings unavailable";
        JSONObject json(){
            JSONObject o=new JSONObject();
            try{
                o.put("status",status);
                if(profile!=null)o.put("model",profile.model).put("userBytes",profile.userBytes);
                if(config!=null){
                    o.put("counterEnabled",config.counterEnabled()).put("counterProtected",config.counterProtected())
                     .put("passwordEnabled",config.protectedMemory()).put("readWriteProtected",config.readWriteProtection())
                     .put("configLocked",config.configLocked()).put("authLimit",config.failedAttemptLimit())
                     .put("mirrorMode",config.mirrorMode()).put("mirrorActive",config.mirrorActive()).put("strongModulation",config.modulation());
                }
                if(count!=null)o.put("counter",count);
                if(staticLocks!=null)o.put("staticLockBits",staticLocks);
                if(dynamicLocks!=null)o.put("dynamicLockBits",dynamicLocks);
                if(capabilityContainer!=null)o.put("capabilityContainer",capabilityContainer);
            }catch(Exception ignored){}
            return o;
        }
    }
    static NtagProfile identify(NfcA a) throws IOException{return NtagProfile.detect(a.transceive(new byte[]{0x60}));}
    static byte[] configBytes(NfcA a,NtagProfile p) throws IOException {
        byte[] b=a.transceive(new byte[]{0x3a,(byte)p.configPage,(byte)(p.configPage+1)});
        if(b==null||b.length!=8)throw new IOException("Configuration unavailable");
        return b;
    }
    static Info inspect(Tag tag){
        Info i=new Info();NfcA a=NfcA.get(tag);if(a==null){i.status="Not an NFC-A chip";return i;}
        try{
            a.connect();
            i.profile=identify(a);
            if(i.profile==null){i.status="Chip not recognized as NTAG213/215/216";return i;}
            try{i.config=new NtagProfile.Config(i.profile,configBytes(a,i.profile));i.status="Public configuration read";}catch(Exception e){i.status="Configuration unavailable or protected";}
            try{
                byte[] b=a.transceive(new byte[]{0x3a,2,3});
                if(b!=null&&b.length==8){
                    i.staticLocks=TagSnapshot.hex(Arrays.copyOfRange(b,2,4));
                    i.capabilityContainer=TagSnapshot.hex(Arrays.copyOfRange(b,4,8));
                }
            }catch(Exception ignored){}
            // Dynamic lock bits only, no user memory or secret pages.
            if(i.config!=null&&!i.config.readWriteProtection())try{
                byte[] b=a.transceive(new byte[]{0x3a,(byte)(i.profile.configPage-1),(byte)(i.profile.configPage-1)});
                if(b!=null&&b.length==4)i.dynamicLocks=TagSnapshot.hex(Arrays.copyOfRange(b,0,3));
            }catch(Exception ignored){}
            // Do not attempt authentication or protected counter access during ordinary scans.
            if(i.config!=null&&!i.config.counterProtected()){
                try{i.count=NtagProfile.counter(a.transceive(new byte[]{0x39,0x02}));}catch(Exception ignored){}
            }
        }catch(Exception e){i.status="Chip type unavailable";}
        finally{try{a.close();}catch(Exception ignored){}}
        return i;
    }
    private static void page(NfcA a,int address,byte[] value) throws IOException{
        if(value.length!=4)throw new IOException("Unexpected page length");
        byte[] cmd={(byte)0xa2,(byte)address,value[0],value[1],value[2],value[3]};
        byte[] ack;
        try{ack=a.transceive(cmd);}finally{Arrays.fill(cmd,(byte)0);}
        if(ack==null||ack.length!=1||(ack[0]&15)!=10)throw new IOException("Chip did not acknowledge write; rescan before retry");
    }
    private static void authenticate(NfcA a,byte[] password) throws IOException{
        if(password==null||password.length!=4)throw new IOException("Current password required");
        byte[] cmd={0x1b,password[0],password[1],password[2],password[3]};
        byte[] result;
        try{result=a.transceive(cmd);}finally{Arrays.fill(cmd,(byte)0);}
        if(result==null||result.length!=2)throw new IOException("Password not accepted");
        Arrays.fill(result,(byte)0);
    }
    // One user-supplied password attempt. No automatic retries, protected data reads, or password recovery.
    static void verifyKnownPassword(Tag tag,NtagProfile.Config expected,byte[] password) throws Exception {
        if(expected==null||!expected.protectedMemory())throw new IOException("Password protection not available");
        NfcA a=NfcA.get(tag);if(a==null)throw new IOException("NFC-A unavailable");
        try{
            a.connect();NtagProfile p=identify(a);if(p==null)throw new IOException("Unsupported chip");
            NtagProfile.Config live=new NtagProfile.Config(p,configBytes(a,p));
            if(!expected.sameSettings(live))throw new IOException("Configuration changed; rescan");
            authenticate(a,password);
        }finally{try{a.close();}catch(Exception ignored){}}
    }
    /** Existing personal write-protected tag; authenticate current password, preserve unrelated settings.
     * Caller checks explicit ownership, same scanned UID and saved backup. No counter/shared-password changes. */
    static void changeExistingPassword(Tag tag,NtagProfile.Config expected,String operation,byte[] current,byte[] next)throws Exception{
        if(ManagerAvailability.existingPassword(ManagerAvailability.Reason.READY,expected,false,true)!=ManagerAvailability.Reason.READY
            ||expected==null||!expected.protectedMemory())throw new IOException("Unsupported password configuration");
        if(!"owner-password-change".equals(operation)&&!"owner-password-disable".equals(operation))throw new IOException("Unsupported operation");
        if("owner-password-change".equals(operation)&&(next==null||next.length!=4))throw new IOException("New password required");
        NfcA a=NfcA.get(tag);if(a==null)throw new IOException("NFC-A unavailable");
        try{
            a.connect();NtagProfile p=identify(a);if(p==null)throw new IOException("Unsupported chip");
            byte[] raw=configBytes(a,p);
            NtagProfile.Config c=new NtagProfile.Config(p,raw);
            if(!expected.sameSettings(c)||ManagerAvailability.existingPassword(ManagerAvailability.Reason.READY,c,false,true)!=ManagerAvailability.Reason.READY)
                throw new IOException("Configuration changed or is restricted; rescan");
            // Current password is always required; only one explicit attempt.
            authenticate(a,current);
            byte[] cfg=Arrays.copyOfRange(raw,0,4);
            if("owner-password-change".equals(operation)){
                page(a,p.configPage+2,next);
                authenticate(a,next); // Confirm intentionally supplied new password, not a retry.
            }else{
                cfg[3]=(byte)255;
                page(a,p.configPage,cfg);
            }
            byte[] after=configBytes(a,p);
            if(!Arrays.equals(cfg,Arrays.copyOfRange(after,0,4))||!Arrays.equals(Arrays.copyOfRange(raw,4,8),Arrays.copyOfRange(after,4,8)))
                throw new IOException("Configuration readback differs; inspect before retry");
        }finally{try{a.close();}catch(Exception ignored){}}
    }
    /** Caller must verify the live tag is a previously enrolled personal tag, with expected NDEF bytes. */
    static void changePersonalSetting(Tag tag,NtagProfile.Config expected,String operation,byte[] current,byte[] next) throws Exception{
        if(expected==null||!expected.basicPersonalSettings())throw new IOException("Unsupported or restricted configuration");
        NfcA a=NfcA.get(tag);if(a==null)throw new IOException("NFC-A unavailable");
        try{
            a.connect();NtagProfile p=identify(a);if(p==null)throw new IOException("Unsupported chip");
            byte[] raw=configBytes(a,p);
            NtagProfile.Config c=new NtagProfile.Config(p,raw);
            if(!expected.sameSettings(c)||!c.basicPersonalSettings())throw new IOException("Configuration changed; rescan");
            byte[] cfg=Arrays.copyOfRange(raw,0,4),access=Arrays.copyOfRange(raw,4,8);
            // No password guessing. Authenticate only an app-enrolled tag with a supplied current password.
            if(c.protectedMemory())authenticate(a,current);
            switch(operation){
                case "counter-enable":
                case "counter-disable":
                    access[0]=(byte)(operation.equals("counter-enable")?(access[0]|16):(access[0]&~16));
                    page(a,p.configPage+1,access);
                    break;
                case "password-enable":
                    if(c.protectedMemory()||next==null||next.length!=4)throw new IOException("Expected unprotected personal tag and new password");
                    page(a,p.configPage+2,next);
                    authenticate(a,next);
                    cfg[3]=4; // write protection only; preserve read access
                    page(a,p.configPage,cfg);
                    break;
                case "password-change":
                    if(!c.protectedMemory()||next==null||next.length!=4)throw new IOException("Expected protected personal tag and new password");
                    page(a,p.configPage+2,next);
                    authenticate(a,next);
                    break;
                case "password-disable":
                    if(!c.protectedMemory())throw new IOException("Already unprotected");
                    cfg[3]=(byte)255; // Does not erase password; disables the write restriction.
                    page(a,p.configPage,cfg);
                    break;
                default:throw new IOException("Unsupported setting");
            }
            byte[] after=configBytes(a,p);
            if(!Arrays.equals(cfg,Arrays.copyOfRange(after,0,4))||!Arrays.equals(access,Arrays.copyOfRange(after,4,8)))
                throw new IOException("Configuration readback differs; rescan before retry");
        } finally {try{a.close();}catch(Exception ignored){}}
    }
}
