package com.zaksecurity.nfctools;

public final class NtagProfileTest {
    static int count;
    static void check(boolean b){if(!b)throw new AssertionError("NTAG profile test "+(count+1));count++;}
    static byte[] ver(int size){return new byte[]{0,4,4,2,1,0,(byte)size,3};}
    static NtagProfile.Config config(NtagProfile p,int mirror,int mirrorPage,int auth0,int access){
        return new NtagProfile.Config(p,new byte[]{(byte)mirror,0,(byte)mirrorPage,(byte)auth0,(byte)access,0,0,0});
    }
    public static void main(String[] args){
        NtagProfile p=NtagProfile.detect(ver(15));
        check(p!=null&&p.model.equals("NTAG213")&&p.configPage==41&&p.userBytes==144);
        NtagProfile p215=NtagProfile.detect(ver(17));check(p215!=null&&p215.configPage==131&&p215.userBytes==504);
        NtagProfile p216=NtagProfile.detect(ver(19));check(p216!=null&&p216.configPage==227&&p216.userBytes==888);
        check(NtagProfile.detect(ver(20))==null);
        check(NtagProfile.detect(new byte[]{0,4,4,3,1,0,15,3})==null);
        check(NtagProfile.detect(new byte[]{0,4,4,2,1,0,15})==null);
        check(NtagProfile.detect(null)==null);
        NtagProfile.Config base=config(p,4,0,255,0);
        check(!base.protectedMemory()&&!base.counterEnabled()&&base.modulation()&&base.basicPersonalSettings());
        NtagProfile.Config ctr=config(p,4,0,255,16);check(ctr.counterEnabled()&&ctr.basicPersonalSettings());
        NtagProfile.Config pwd=config(p,4,0,4,0);check(pwd.protectedMemory()&&!pwd.readWriteProtection()&&pwd.basicPersonalSettings());
        check(!config(p,4,0,4,128).basicPersonalSettings());
        check(!config(p,4,0,255,64).basicPersonalSettings());
        check(!config(p,4,0,255,8).basicPersonalSettings());
        check(!config(p,4,0,255,1).basicPersonalSettings());
        check(!config(p,4,0,12,0).basicPersonalSettings());
        check(config(p,132,5,255,0).mirrorActive()&&!config(p,132,5,255,0).basicPersonalSettings());
        check(base.sameSettings(config(p,4,0,255,0))&&!base.sameSettings(ctr)&&!base.sameSettings(config(p215,4,0,255,0)));
        check(NtagProfile.counter(new byte[]{0x01,0x02,0x03})==0x030201);
        check(NtagProfile.counter(new byte[]{(byte)255,(byte)255,(byte)255})==16777215);
        check(NtagProfile.counter(new byte[]{0x0A})==null);
        check(NtagProfile.counter(null)==null);
        System.out.println(count+" NTAG profile tests passed");
    }
}
