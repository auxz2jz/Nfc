package com.zaksecurity.nfctools;
import static com.zaksecurity.nfctools.ManagerAvailability.Reason.*;

public final class ExistingPasswordPolicyTest {
    static int count;
    static void check(boolean b){if(!b)throw new AssertionError("Existing password policy test "+(count+1));count++;}
    static final NtagProfile p=NtagProfile.detect(new byte[]{0,4,4,2,1,0,17,3});
    static NtagProfile.Config cfg(int auth,int access,int mirror,int mirrorPage){return new NtagProfile.Config(p,new byte[]{(byte)mirror,0,(byte)mirrorPage,(byte)auth,(byte)access,0,0,0});}
    public static void main(String[] args){
        NtagProfile.Config current=cfg(5,16,4,0),limited=cfg(5,17,4,0),counterProtected=cfg(5,24,4,0),locked=cfg(5,80,4,0),readWrite=cfg(5,144,4,0),off=cfg(255,16,4,0),mirror=cfg(5,16,132,5);
        check(ManagerAvailability.verifyPassword(false,false,false,null)==NOT_SCANNED);
        check(ManagerAvailability.verifyPassword(true,false,true,current)==UID_UNKNOWN);
        check(ManagerAvailability.verifyPassword(true,true,false,null)==UNSUPPORTED_CHIP);
        check(ManagerAvailability.verifyPassword(true,true,true,null)==CONFIG_UNAVAILABLE);
        check(ManagerAvailability.verifyPassword(true,true,true,off)==PASSWORD_OFF);
        check(ManagerAvailability.verifyPassword(true,true,true,current)==READY);
        check(ManagerAvailability.verifyPassword(true,true,true,locked)==READY);
        check(ManagerAvailability.verifyPassword(true,true,true,limited)==READY);
        check(ManagerAvailability.verifyPassword(true,true,true,counterProtected)==READY);
        check(ManagerAvailability.existingPassword(READY,current,false,true)==READY);
        check(ManagerAvailability.existingPassword(READY,current,false,false)==BACKUP_REQUIRED);
        check(ManagerAvailability.existingPassword(READY,current,true,true)==MANAGED_STATE_CHANGED);
        check(ManagerAvailability.existingPassword(READY,locked,false,true)==CONFIG_LOCKED);
        check(ManagerAvailability.existingPassword(READY,readWrite,false,true)==READ_WRITE_PROTECTED);
        check(ManagerAvailability.existingPassword(READY,counterProtected,false,true)==COUNTER_PASSWORD);
        check(ManagerAvailability.existingPassword(READY,limited,false,true)==LIMITED_ATTEMPTS);
        check(ManagerAvailability.existingPassword(READY,off,false,true)==PASSWORD_OFF);
        check(ManagerAvailability.existingPassword(READY,mirror,false,true)==READY);
        check(ManagerAvailability.existingPassword(CONFIG_UNAVAILABLE,null,false,true)==CONFIG_UNAVAILABLE);
        check(ManagerAvailability.content(true,false,false,true,current,false)==NOT_REGISTERED);
        check(ManagerAvailability.hardware(true,false,false,true,current,false)!=READY);
        System.out.println(count+" existing-password policy tests passed");
    }
}
