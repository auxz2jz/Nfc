package com.zaksecurity.nfctools;

/** NTAG21x profile detection and parsing. Version signatures are not proof of chip authenticity. */
final class NtagProfile {
    final String model; final int configPage,userBytes;
    private NtagProfile(String m,int p,int b){model=m;configPage=p;userBytes=b;}
    static NtagProfile detect(byte[] v){
        if(v==null||v.length!=8||v[0]!=0||v[1]!=4||v[2]!=4||v[3]!=2||v[4]!=1||v[5]!=0||v[7]!=3)return null;
        switch(v[6]&255){
            case 15:return new NtagProfile("NTAG213",41,144);
            case 17:return new NtagProfile("NTAG215",131,504);
            case 19:return new NtagProfile("NTAG216",227,888);
            default:return null;
        }
    }
    static final class Config {
        final NtagProfile profile; final int mirror,mirrorPage,auth0,access;
        Config(NtagProfile p,byte[] data){
            if(p==null||data==null||data.length!=8)throw new IllegalArgumentException("Invalid configuration response");
            profile=p;mirror=data[0]&255;mirrorPage=data[2]&255;auth0=data[3]&255;access=data[4]&255;
        }
        boolean protectedMemory(){return auth0<=profile.configPage+3;}
        boolean readWriteProtection(){return (access&128)!=0;}
        boolean configLocked(){return (access&64)!=0;}
        boolean counterEnabled(){return (access&16)!=0;}
        boolean counterProtected(){return (access&8)!=0;}
        int failedAttemptLimit(){return access&7;}
        int mirrorMode(){return mirror>>>6;}
        boolean mirrorActive(){return mirrorMode()!=0&&mirrorPage>=4&&mirrorPage<profile.configPage;}
        boolean modulation(){return (mirror&4)!=0;}
        boolean basicPersonalSettings(){return !configLocked()&&!readWriteProtection()&&!counterProtected()&&failedAttemptLimit()==0&&!mirrorActive()&&(!protectedMemory()||auth0==4);}
        boolean sameSettings(Config c){return c!=null&&profile.configPage==c.profile.configPage&&mirror==c.mirror&&mirrorPage==c.mirrorPage&&auth0==c.auth0&&access==c.access;}
    }
    static Integer counter(byte[] b){return b!=null&&b.length==3?(b[0]&255)|((b[1]&255)<<8)|((b[2]&255)<<16):null;}
}
