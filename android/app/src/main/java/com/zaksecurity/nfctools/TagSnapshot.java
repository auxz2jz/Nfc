package com.zaksecurity.nfctools;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.util.Base64;
import org.json.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.time.Instant;

final class TagSnapshot {
    String name, uid, captured, ndefType, origin;
    String[] tech;
    int maxBytes;
    Boolean writable;
    byte[] ndef;
    JSONObject scanLocation, chipInfo;
    NtagInspector.Info liveChip;
    String locationStatus="Not recorded (older backup or non-scan)";
    TagSnapshot(String name, String uid, String captured, String type, String[] tech, int maxBytes, Boolean writable, byte[] bytes, String origin){
        this.name=name;this.uid=uid;this.captured=captured;this.ndefType=type;this.tech=tech;this.maxBytes=maxBytes;this.writable=writable;this.ndef=bytes;this.origin=origin;
    }
    static String hex(byte[] b){ if(b==null)return "Unavailable";StringBuilder s=new StringBuilder();for(byte v:b){if(s.length()>0)s.append(':');s.append(String.format(Locale.ROOT,"%02X",v&255));}return s.toString(); }
    static byte[] b64(String s) { return Base64.decode(s,Base64.DEFAULT); }
    static String enc(byte[] b){return Base64.encodeToString(b,Base64.NO_WRAP);}
    static String norm(String s){ if(s==null)return "";return s.trim().replace(":","").replace("-","").toUpperCase(Locale.ROOT); }
    static String visible(String s){return s==null||s.isEmpty()?"Unavailable":s;}
    NdefRecord[] records() {try{return ndef==null?new NdefRecord[0]:new NdefMessage(ndef).getRecords();}catch(Exception e){return new NdefRecord[0];}}
    JSONObject toJson() throws JSONException {
        JSONObject o=new JSONObject();o.put("format","zak-native-nfc-backup").put("version",1)
          .put("name",name).put("hardwareUid",uid).put("capturedAt",captured).put("ndefType",ndefType)
          .put("technologies",new JSONArray(Arrays.asList(tech))).put("maxBytes",maxBytes)
          .put("writable",writable==null?JSONObject.NULL:writable).put("ndefMessageBase64",ndef==null?JSONObject.NULL:enc(ndef)).put("origin",origin);
        o.put("locationStatus",locationStatus);
        if(scanLocation!=null)o.put("scanLocation",scanLocation);
        if(chipInfo!=null)o.put("chipInfo",chipInfo);
        return o;
    }
    static TagSnapshot fromJson(JSONObject o) throws Exception {
        if("zak-native-nfc-backup".equals(o.optString("format")) && o.optInt("version")==1){
            JSONArray ta=o.optJSONArray("technologies");List<String> tech=new ArrayList<>(); if(ta!=null)for(int i=0;i<ta.length();i++)tech.add(ta.getString(i));
            byte[] data=o.isNull("ndefMessageBase64")?null:b64(o.getString("ndefMessageBase64"));
            if(data!=null){if(data.length>131072)throw new Exception("NDEF message too large");new NdefMessage(data);}
            TagSnapshot snapshot=new TagSnapshot(o.optString("name","Imported tag"),o.optString("hardwareUid",""),o.optString("capturedAt",Instant.now().toString()),o.optString("ndefType","Unknown"),tech.toArray(new String[0]),o.optInt("maxBytes",-1),o.isNull("writable")?null:o.getBoolean("writable"),data,"Imported/native");
            snapshot.locationStatus=o.optString("locationStatus","Not recorded (older backup)");
            snapshot.chipInfo=o.optJSONObject("chipInfo");
            snapshot.scanLocation=validatedLocation(o.optJSONObject("scanLocation"));
            if(snapshot.scanLocation==null&&"Captured".equals(snapshot.locationStatus))snapshot.locationStatus="Unavailable (invalid location data)";
            return snapshot;
        }
        if("zak-ndef-backup".equals(o.optString("format")) && o.optInt("version")==1){
            JSONArray a=o.getJSONArray("records");List<NdefRecord> records=new ArrayList<>();
            for(int i=0;i<a.length();i++)records.add(webRecord(a.getJSONObject(i),0));
            byte[] data=records.isEmpty()?null:new NdefMessage(records.toArray(new NdefRecord[0])).toByteArray();
            return new TagSnapshot(o.optString("name","Web backup"),o.optString("sourceUid",""),o.optString("capturedAt",Instant.now().toString()),"Web NFC",new String[0],-1,null,data,"Imported/web; reconstructed NDEF");
        }
        throw new Exception("Unsupported backup format");
    }
    static JSONObject validatedLocation(JSONObject o){
        if(o==null)return null;
        try{
            double lat=o.getDouble("latitude"),lon=o.getDouble("longitude"),accuracy=o.getDouble("accuracyMeters");
            long offset=o.getLong("fixOffsetMs");
            String time=o.getString("fixTime"),provider=o.getString("provider");
            if(!Double.isFinite(lat)||!Double.isFinite(lon)||!Double.isFinite(accuracy)||lat< -90||lat>90||lon< -180||lon>180||accuracy<0||offset< -ScanFix.MAX_BEFORE_MS||offset>ScanFix.MAX_AFTER_MS)return null;
            Instant.parse(time);
            return new JSONObject().put("latitude",lat).put("longitude",lon).put("accuracyMeters",accuracy).put("fixTime",time).put("fixOffsetMs",offset).put("provider",provider);
        }catch(Exception e){return null;}
    }
    void attachLocation(ScanFix fix,long scanElapsedMs,String unavailable){
        scanLocation=null;
        locationStatus=unavailable;
        if(fix==null)return;
        try{
            scanLocation=new JSONObject().put("latitude",fix.latitude).put("longitude",fix.longitude)
                .put("accuracyMeters",(double)fix.accuracy).put("fixTime",Instant.ofEpochMilli(fix.timeMs).toString())
                .put("fixOffsetMs",fix.offsetMs(scanElapsedMs)).put("provider",fix.provider);
            locationStatus="Captured";
        }catch(Exception ignored){locationStatus="Unavailable";}
    }
    String locationSummary(){
        if(scanLocation==null)return locationStatus;
        return String.format(Locale.US,"Latitude: %.6f\nLongitude: %.6f\nAccuracy: ±%.1f m\nProvider: %s\nFix time: %s\nFix offset: %+.1f s from scan",
            scanLocation.optDouble("latitude"),scanLocation.optDouble("longitude"),scanLocation.optDouble("accuracyMeters"),
            scanLocation.optString("provider"),scanLocation.optString("fixTime"),scanLocation.optLong("fixOffsetMs")/1000.0);
    }
    static NdefRecord webRecord(JSONObject r,int depth) throws Exception {
        if(depth>24)throw new Exception("Too much record nesting");
        String type=r.getString("recordType");byte[] id=r.isNull("id")?new byte[0]:r.getString("id").getBytes(StandardCharsets.UTF_8);
        byte[] p=r.isNull("payloadBase64")?new byte[0]:b64(r.getString("payloadBase64"));
        if("empty".equals(type))return new NdefRecord(NdefRecord.TNF_EMPTY,new byte[0],new byte[0],new byte[0]);
        if("mime".equals(type))return new NdefRecord(NdefRecord.TNF_MIME_MEDIA,r.getString("mediaType").getBytes(StandardCharsets.US_ASCII),id,p);
        if("unknown".equals(type))return new NdefRecord(NdefRecord.TNF_UNKNOWN,new byte[0],id,p);
        if("text".equals(type)){
            String lang=r.isNull("lang")?"en":r.getString("lang");byte[] l=lang.getBytes(StandardCharsets.US_ASCII);
            if(l.length>63)throw new Exception("Invalid text language length");
            byte[] raw=new byte[1+l.length+p.length];raw[0]=(byte)(l.length|(r.optString("encoding").startsWith("utf-16")?128:0));
            System.arraycopy(l,0,raw,1,l.length);System.arraycopy(p,0,raw,1+l.length,p.length);
            return new NdefRecord(NdefRecord.TNF_WELL_KNOWN,NdefRecord.RTD_TEXT,id,raw);
        }
        if("url".equals(type)){byte[] raw=new byte[1+p.length];System.arraycopy(p,0,raw,1,p.length);return new NdefRecord(NdefRecord.TNF_WELL_KNOWN,NdefRecord.RTD_URI,id,raw);}
        if("absolute-url".equals(type))return new NdefRecord(NdefRecord.TNF_ABSOLUTE_URI,p,id,new byte[0]);
        if("smart-poster".equals(type)||type.contains(":")){
            if(r.isNull("payloadBase64")){JSONArray nested=r.optJSONArray("nested");if(nested==null)throw new Exception("Missing nested payload");List<NdefRecord> l=new ArrayList<>();for(int i=0;i<nested.length();i++)l.add(webRecord(nested.getJSONObject(i),depth+1));p=new NdefMessage(l.toArray(new NdefRecord[0])).toByteArray();}
            return new NdefRecord("smart-poster".equals(type)?NdefRecord.TNF_WELL_KNOWN:NdefRecord.TNF_EXTERNAL_TYPE,"smart-poster".equals(type)?NdefRecord.RTD_SMART_POSTER:type.getBytes(StandardCharsets.UTF_8),id,p);
        }
        throw new Exception("Web backup contains unsupported type: "+type);
    }
    static String preview(NdefRecord r){
        try{
            if(r.toUri()!=null)return r.toUri().toString();
            if(r.getTnf()==NdefRecord.TNF_WELL_KNOWN&&Arrays.equals(r.getType(),NdefRecord.RTD_TEXT)){
                byte[] p=r.getPayload();if(p.length==0)return "";int n=p[0]&63;
                if(n+1<=p.length)return new String(p,n+1,p.length-n-1,(p[0]&128)==0?StandardCharsets.UTF_8:StandardCharsets.UTF_16);
            }
            if(r.getTnf()==NdefRecord.TNF_MIME_MEDIA){String mime=new String(r.getType(),StandardCharsets.US_ASCII);if(mime.startsWith("text/")||mime.contains("json"))return new String(r.getPayload(),StandardCharsets.UTF_8);}
        }catch(Exception ignored){}
        return "(binary or nested payload)";
    }
    String chipSummary(){
        if(chipInfo==null)return "Not inspected";
        JSONObject o=chipInfo;
        StringBuilder s=new StringBuilder(o.optString("model","Unknown chip"));
        s.append("\n").append(o.optString("status","Configuration unavailable"));
        if(o.has("userBytes"))s.append("\nChip user memory: ").append(o.optInt("userBytes")).append(" bytes");
        if(o.has("staticLockBits"))s.append("\nStatic lock bits: ").append(o.optString("staticLockBits"));
        if(o.has("dynamicLockBits"))s.append("\nDynamic lock bits: ").append(o.optString("dynamicLockBits"));
        if(o.has("capabilityContainer"))s.append("\nCapability container: ").append(o.optString("capabilityContainer"));
        s.append("\nHardware counter: ").append(o.has("counter")?o.optString("counter"):"Unavailable");
        if(o.has("counterEnabled")){
            s.append("\nCounter enabled: ").append(o.optBoolean("counterEnabled")?"Yes":"No");
            s.append("\nCounter password protected: ").append(o.optBoolean("counterProtected")?"Yes":"No");
            s.append("\nPassword protection: ").append(o.optBoolean("passwordEnabled")?(o.optBoolean("readWriteProtected")?"Read + write":"Write only"):"Off");
            s.append("\nConfiguration permanently locked: ").append(o.optBoolean("configLocked")?"Yes":"No");
            s.append("\nFailed password attempt limit: ").append(o.optInt("authLimit")==0?"Not limited":o.optString("authLimit"));
            int mode=o.optInt("mirrorMode");
            s.append("\nUID/counter mirror: ").append(o.optBoolean("mirrorActive")?(mode==1?"UID":mode==2?"Counter":"UID + counter"):"Off");
            s.append("\nStrong modulation: ").append(o.optBoolean("strongModulation")?"On":"Off");
        }
        return s.toString();
    }
    String summary(){
        StringBuilder s=new StringBuilder();
        s.append("Hardware ID (UID): ").append(visible(uid)).append("\nCaptured: ").append(captured)
          .append("\nTag format: ").append(visible(ndefType)).append("\nTechnologies: ").append(tech.length==0?"Unavailable":String.join(", ",tech))
          .append("\nCapacity: ").append(maxBytes>=0?maxBytes+" bytes":"Unavailable").append("\nWritable: ").append(writable==null?"Unknown":writable?"Yes":"No")
          .append("\nNDEF message: ").append(ndef==null?"Unavailable / not formatted":ndef.length+" bytes").append("\nRecord count: ").append(records().length);
        s.append("\n\nChip information:\n").append(chipSummary());
        s.append("\n\nScan location (phone metadata):\n").append(locationSummary());
        int i=0; for(NdefRecord r:records()){
            s.append("\n\nRECORD ").append(++i).append("\nTNF: ").append(r.getTnf()).append("\nType: ").append(new String(r.getType(),StandardCharsets.UTF_8))
              .append("\nNDEF Record ID (hex): ").append(r.getId().length==0?"Not present":hex(r.getId()))
              .append("\nPayload length: ").append(r.getPayload().length).append("\nDecoded: ").append(preview(r))
              .append("\nPayload hex: ").append(hex(r.getPayload()));
        }
        if(ndef!=null)s.append("\n\nSerialized NDEF hex:\n").append(hex(ndef));
        return s.toString();
    }
}
