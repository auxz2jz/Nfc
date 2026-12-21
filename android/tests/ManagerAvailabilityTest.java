package com.zaksecurity.nfctools;
import static com.zaksecurity.nfctools.ManagerAvailability.Reason.*;

public final class ManagerAvailabilityTest {
    static int count;
    static void check(boolean b){if(!b)throw new AssertionError("Manager availability test "+(count+1));count++;}
    static final NtagProfile p=NtagProfile.detect(new byte[]{0,4,4,2,1,0,15,3});
    static NtagProfile.Config config(int auth,int access){return new NtagProfile.Config(p,new byte[]{4,0,0,(byte)auth,(byte)access,0,0,0});}
    public static void main(String[] args){
        NtagProfile.Config blank=config(255,0),protectedTag=config(4,0),locked=config(255,64),advanced=config(4,128),counter=config(255,16);
        check(ManagerAvailability.registration(false,false,false,false,false,null)==NOT_SCANNED);
        check(ManagerAvailability.registration(true,true,false,false,true,blank)==NOT_BLANK);
        check(ManagerAvailability.registration(true,true,false,true,true,null)==CONFIG_UNAVAILABLE);
        check(ManagerAvailability.registration(true,true,false,true,true,protectedTag)==PASSWORD_ON);
        check(ManagerAvailability.registration(true,true,false,true,true,locked)==CONFIG_LOCKED);
        check(ManagerAvailability.registration(true,true,false,true,true,blank)==READY);
        check(ManagerAvailability.registration(true,true,true,true,true,blank)==ALREADY_REGISTERED);
        check(ManagerAvailability.hardware(false,false,false,false,null,false)==NOT_SCANNED);
        check(ManagerAvailability.hardware(true,false,false,false,null,false)==UNSUPPORTED_CHIP);
        check(ManagerAvailability.hardware(true,false,false,true,null,false)==CONFIG_UNAVAILABLE);
        check(ManagerAvailability.hardware(true,false,false,true,locked,false)==CONFIG_LOCKED);
        check(ManagerAvailability.hardware(true,true,true,true,advanced,true)==UNSUPPORTED_SETTINGS);
        check(ManagerAvailability.hardware(true,false,false,true,blank,false)==NOT_REGISTERED);
        check(ManagerAvailability.hardware(true,false,true,true,blank,false)==CONTENT_CHANGED);
        check(ManagerAvailability.hardware(true,true,true,true,protectedTag,false)==PASSWORD_STATE_MISMATCH);
        check(ManagerAvailability.hardware(true,true,true,true,protectedTag,true)==READY);
        check(ManagerAvailability.option(NOT_REGISTERED,protectedTag,"password-disable")==NOT_REGISTERED);
        check(ManagerAvailability.option(READY,blank,"password-enable")==READY);
        check(ManagerAvailability.option(READY,blank,"password-change")==PASSWORD_OFF);
        check(ManagerAvailability.option(READY,blank,"password-disable")==PASSWORD_OFF);
        check(ManagerAvailability.option(READY,protectedTag,"password-enable")==PASSWORD_ON);
        check(ManagerAvailability.option(READY,protectedTag,"password-change")==READY);
        check(ManagerAvailability.option(READY,protectedTag,"password-disable")==READY);
        check(ManagerAvailability.option(READY,counter,"counter-enable")==COUNTER_ON);
        check(ManagerAvailability.option(READY,counter,"counter-disable")==READY);
        check(ManagerAvailability.option(READY,blank,"counter-disable")==COUNTER_OFF);
        check(ManagerAvailability.content(true,false,false,true,blank,false)==NOT_REGISTERED);
        check(ManagerAvailability.content(true,false,true,true,blank,false)==CONTENT_CHANGED);
        check(ManagerAvailability.content(true,true,true,true,protectedTag,true)==NEED_PASSWORD_DISABLE);
        check(ManagerAvailability.content(true,true,true,false,blank,false)==WRITE_UNAVAILABLE);
        check(ManagerAvailability.content(true,true,true,true,blank,false)==READY);
        check(ManagerAvailability.apply(NOT_REGISTERED,100,50,true)==NOT_REGISTERED);
        check(ManagerAvailability.apply(READY,-1,50,true)==CAPACITY_UNKNOWN);
        check(ManagerAvailability.apply(READY,10,50,true)==TOO_LARGE);
        check(ManagerAvailability.apply(READY,100,50,false)==NO_DRAFT_CHANGE);
        check(ManagerAvailability.apply(READY,100,50,true)==READY);
        for(ManagerAvailability.Reason r:ManagerAvailability.Reason.values())check(r.message!=null&&!r.message.isEmpty());
        System.out.println(count+" manager availability tests passed");
    }
}
