package com.zaksecurity.nfctools;

import java.util.List;

/** Immutable location observation, timed using elapsed realtime rather than wall-clock changes. */
final class ScanFix {
    static final long MAX_BEFORE_MS=10000, MAX_AFTER_MS=8000;
    final double latitude, longitude;
    final float accuracy;
    final String provider;
    final long timeMs, elapsedMs;
    ScanFix(double latitude,double longitude,float accuracy,String provider,long timeMs,long elapsedMs){
        this.latitude=latitude;this.longitude=longitude;this.accuracy=accuracy;
        this.provider=provider;this.timeMs=timeMs;this.elapsedMs=elapsedMs;
    }
    boolean valid(){
        return Double.isFinite(latitude)&&Double.isFinite(longitude)&&latitude>=-90&&latitude<=90&&longitude>=-180&&longitude<=180
            &&Float.isFinite(accuracy)&&accuracy>=0&&timeMs>0&&elapsedMs>0;
    }
    long offsetMs(long scanElapsedMs){return elapsedMs-scanElapsedMs;}
    static ScanFix choose(List<ScanFix> fixes,long scanElapsedMs){
        ScanFix best=null;
        for(ScanFix f:fixes){
            if(f==null||!f.valid())continue;
            long offset=f.offsetMs(scanElapsedMs);
            if(offset < -MAX_BEFORE_MS || offset > MAX_AFTER_MS)continue;
            if(best==null || quality(f,scanElapsedMs)<quality(best,scanElapsedMs))best=f;
        }
        return best;
    }
    // Balance reported horizontal accuracy against temporal separation; neither implies an exact position.
    private static double quality(ScanFix f,long scanElapsedMs){
        return f.accuracy+Math.abs(f.offsetMs(scanElapsedMs))/1000.0*3.0;
    }
}
