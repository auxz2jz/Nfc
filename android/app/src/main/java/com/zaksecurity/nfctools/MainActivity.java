package com.zaksecurity.nfctools;

import android.Manifest;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.nfc.*;
import android.nfc.cardemulation.CardEmulation;
import android.nfc.tech.*;
import android.os.*;
import android.provider.Settings;
import android.util.AtomicFile;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

public class MainActivity extends Activity implements NfcAdapter.ReaderCallback {
    final int BG=0xff111820, PANEL=0xff202b36, INSET=0xff16212b, TEXT=0xffe9f1f6, MUTED=0xffafc2d2, GREEN=0xff74e5b2, WARN=0xffffc978, BLUE=0xff9ac8ff;
    final String[] tabs={"Scan","Backups","Write","Manage","Compare","Emulate","Patrol","Logs"};
    final Handler handler=new Handler(Looper.getMainLooper());
    final AtomicReference<Request> pending=new AtomicReference<>();
    final List<TagSnapshot> backups=new ArrayList<>();
    final List<JSONObject> diagnostics=new ArrayList<>();
    final List<JSONObject> patrolLogs=new ArrayList<>();
    final String[] sides={"A","B"};
    final TagSnapshot[] compare={null,null};
    NfcAdapter adapter;
    LinearLayout body, root;
    TextView statusView,emulationDetails;
    TagSnapshot emulationRequested;
    boolean hceFresh=true;
    int lastLoggedReads=0;
    String status="Ready", tab="Scan";
    TagSnapshot last=null, selected=null, writeSnapshot=null;
    volatile boolean busy=false;
    boolean resumed=false, emulating=false;
    String storageError="";
    String mockOfficer="", shiftSite="", shiftStarted="";
    String exportData=null;
    static final int PICK_IMPORT=61, SAVE_EXPORT=62, LOCATION_PERMISSION=63;
    LocationManager locationManager;
    LocationListener locationListener;
    final List<ScanFix> locationFixes=new ArrayList<>();
    Runnable locationWait;
    long waitingScanElapsedMs;
    String locationReason="Location not requested";
    boolean locationEnabled=true;
    boolean fineLocation(){return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
    boolean coarseLocation(){return checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
    boolean locationGranted(){return fineLocation()||coarseLocation();}
    boolean locationWasAsked(){return getPreferences(MODE_PRIVATE).getBoolean("locationPermissionAsked",false);}
    void requestScanLocation(){
        getPreferences(MODE_PRIVATE).edit().putBoolean("locationPermissionAsked",true).apply();
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},LOCATION_PERMISSION);
    }
    @Override public void onRequestPermissionsResult(int requestCode,String[] permissions,int[] grantResults){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults);
        if(requestCode==LOCATION_PERMISSION){
            setStatus(locationGranted()?"Location permission granted. Tap Scan again.":"Location permission not granted. NFC scans still work.");
            render();
        }
    }
    void locationControls(){
        boolean granted=locationGranted();
        panelText(body,"Scan location: "+(locationEnabled?"ON":"OFF")+"\nPermission: "+(fineLocation()?"Precise":granted?"Approximate":"Not granted"));
        button(body,locationEnabled?"Turn scan location off":"Turn scan location on",()->{
            if(busy){setStatus("Finish the current scan first.");return;}
            cancelScan(false);locationEnabled=!locationEnabled;
            getPreferences(MODE_PRIVATE).edit().putBoolean("locationEnabled",locationEnabled).apply();
            setStatus("Scan location "+(locationEnabled?"enabled.":"disabled."));render();
        },false);
        if(locationEnabled&&!fineLocation()){
            button(body,granted?"Location permission settings":"Grant location permission",()->{
                if(busy)return;cancelScan(false);
                if(locationWasAsked())startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName())));
                else requestScanLocation();
            },false);
        }
        note(body,"Coordinates are phone metadata, captured during scans only. Saved backups and test checkpoint logs include the location; physical NFC contents are unchanged.");
    }
    void recordFix(Location l){
        if(l==null||!l.hasAccuracy())return;
        ScanFix f=new ScanFix(l.getLatitude(),l.getLongitude(),l.getAccuracy(),l.getProvider()==null?"unknown":l.getProvider(),l.getTime(),l.getElapsedRealtimeNanos()/1000000L);
        if(!f.valid())return;
        locationFixes.add(f);
        if(locationFixes.size()>80)locationFixes.remove(0);
        if(locationWait!=null&&ScanFix.choose(locationFixes,waitingScanElapsedMs)!=null)finishLocationWait();
    }
    void startLocation(Request r){
        stopLocation();locationFixes.clear();
        r.captureLocation=locationEnabled&&!r.kind.equals("write")&&!r.kind.equals("manage-action");
        if(!r.captureLocation){locationReason="Location tagging disabled";return;}
        if(!locationGranted()){locationReason="Unavailable (permission not granted)";return;}
        if(locationManager==null){locationReason="Unavailable (no location service)";return;}
        locationReason="Unavailable (no recent location fix)";
        LocationListener listener=new LocationListener(){
            @Override public void onLocationChanged(Location l){if(locationListener==this)recordFix(l);}
            @Override public void onProviderEnabled(String provider){}
            @Override public void onProviderDisabled(String provider){}
            @Override public void onStatusChanged(String provider,int status,Bundle extras){}
        };
        locationListener=listener;
        boolean registered=false;
        for(String provider:new String[]{LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER}){
            if(LocationManager.GPS_PROVIDER.equals(provider)&&!fineLocation())continue;
            try{
                if(!locationManager.isProviderEnabled(provider))continue;
                locationManager.requestLocationUpdates(provider,500L,0f,listener,Looper.getMainLooper());
                registered=true;
                Location cached=locationManager.getLastKnownLocation(provider);
                if(cached!=null&&SystemClock.elapsedRealtime()-cached.getElapsedRealtimeNanos()/1000000L<=ScanFix.MAX_BEFORE_MS)recordFix(cached);
            }catch(Exception ignored){}
        }
        if(!registered){stopLocation();locationReason="Unavailable (location services off or no permitted provider)";}
    }
    void stopLocation(){
        if(locationListener!=null&&locationManager!=null)try{locationManager.removeUpdates(locationListener);}catch(Exception ignored){}
        locationListener=null;
    }
    void finishLocationWait(){
        Runnable finish=locationWait;
        if(finish==null)return;
        locationWait=null;handler.removeCallbacks(finish);finish.run();
    }
    static class Request {
        final String kind; final TagSnapshot source; final boolean allowFormat; boolean captureLocation; ManagerAction managerAction;
        Request(String k,TagSnapshot s,boolean f){kind=k;source=s;allowFormat=f;}
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        adapter=NfcAdapter.getDefaultAdapter(this);
        locationManager=(LocationManager)getSystemService(LOCATION_SERVICE);
        locationEnabled=getPreferences(MODE_PRIVATE).getBoolean("locationEnabled",true);
        loadStore();
        stopEmulation(false);
        if(state!=null){tab=state.getString("tab","Scan");status="Emulate".equals(tab)?"Emulation stopped after app restart. Tap Start to arm it again.":state.getString("status","Ready");}
        render();
        diag("START", "Android "+Build.VERSION.SDK_INT+"; NFC "+(adapter!=null)+"; HCE "+supportsHce());
    }
    @Override public void onSaveInstanceState(Bundle s){s.putString("tab",tab);s.putString("status",status);super.onSaveInstanceState(s);}
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);render();}
    @Override protected void onResume(){
        super.onResume();resumed=true;render();
        if(emulationRequested!=null&&"Emulate".equals(tab))handler.post(()->{
            if(resumed&&emulationRequested!=null&&"Emulate".equals(tab)&&!emulating)activateRequested();
        });
    }
    @Override protected void onPause(){
        suspendEmulation();resumed=false;cancelScan(false);stopLocation();finishLocationWait();super.onPause();
    }
    @Override protected void onDestroy(){stopEmulation(false);stopLocation();locationWait=null;handler.removeCallbacksAndMessages(null);super.onDestroy();}
    boolean supportsHce(){return getPackageManager().hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION);}
    int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+0.5f);}
    GradientDrawable rounded(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);return l;}
    TextView label(String s, int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,dp(4),0,dp(5));return t;}
    void add(LinearLayout l,View v){l.addView(v,new LinearLayout.LayoutParams(-1,-2));}
    void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(-1,dp(n)));}
    void heading(LinearLayout l,String s){TextView t=label(s,22,TEXT);t.setTypeface(null,Typeface.BOLD);add(l,t);}
    void note(LinearLayout l,String s){add(l,label(s,14,MUTED));}
    TextView panelText(LinearLayout l,String s){TextView t=label(s,14,TEXT);t.setTextIsSelectable(true);t.setPadding(dp(12),dp(9),dp(12),dp(9));t.setBackground(rounded(INSET,10));add(l,t);return t;}
    Button btn(String s,Runnable action,boolean accent){
        Button b=new Button(this);b.setText(s);b.setTextSize(14);b.setAllCaps(false);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));
        b.setTextColor(accent?BG:TEXT); b.setBackgroundTintList(ColorStateList.valueOf(accent?GREEN:PANEL));b.setOnClickListener(v->action.run());return b;
    }
    void button(LinearLayout l,String s,Runnable action,boolean accent){add(l,btn(s,action,accent));}
    EditText input(LinearLayout l,String hint,String initial,boolean multiline){
        EditText e=new EditText(this);e.setTextColor(TEXT);e.setHintTextColor(MUTED);e.setHint(hint);e.setText(initial);e.setTextSize(15);e.setSingleLine(!multiline);
        if(multiline)e.setMinLines(3); e.setPadding(dp(10),dp(7),dp(10),dp(7)); e.setBackground(rounded(INSET,8));add(l,e);gap(l,6);return e;
    }
    void setStatus(String s){status=s;if(statusView!=null)statusView.setText(s);}
    void go(String t){if(busy){setStatus("Wait for the current NFC operation to complete.");return;}if(t.equals(tab)){render();return;}cancelScan(false);if(!"Emulate".equals(t))stopEmulation(false);tab=t;status="Ready";render();}
    void render(){
        emulationDetails=null;
        if("Emulate".equals(tab)&&emulationRequested!=null)status=emulationBanner();
        root=column();root.setBackgroundColor(BG);root.setPadding(dp(14),dp(10),dp(14),dp(10));
        if(Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets b=i.getInsets(WindowInsets.Type.systemBars());v.setPadding(dp(14)+b.left,dp(10)+b.top,dp(14)+b.right,dp(10)+b.bottom);return i;});
        else root.setFitsSystemWindows(true);
        TextView title=label("ZAK NFC Tools",24,TEXT);title.setTypeface(null,Typeface.BOLD);add(root,title);
        note(root,"Native Android  •  v0.1.5  •  Offline");
        LinearLayout nav=column();
        for(int i=0;i<tabs.length;i+=4){
            LinearLayout line=row();
            for(int j=i;j<Math.min(i+4,tabs.length);j++){
                String t=tabs[j];Button b=btn(t,()->go(t),t.equals(tab));b.setTextSize(11);b.setPadding(dp(2),0,dp(2),0);
                line.addView(b,new LinearLayout.LayoutParams(0,dp(48),1));
            }add(nav,line);
        }add(root,nav);
        statusView=label(status,14,GREEN);statusView.setPadding(dp(10),dp(8),dp(10),dp(8));statusView.setBackground(rounded(PANEL,8));add(root,statusView);
        if(adapter==null)note(root,"No NFC adapter detected. Backups and comparisons still work.");
        else if(!adapter.isEnabled())button(root,"Enable NFC in Settings",()->startActivity(new Intent(Settings.ACTION_NFC_SETTINGS)),true);
        ScrollView sc=new ScrollView(this);sc.setFillViewport(false);body=column();body.setPadding(0,dp(12),0,dp(24));sc.addView(body,new ScrollView.LayoutParams(-1,-2));root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
        switch(tab){case "Backups":backupsScreen();break;case "Write":writeScreen();break;case "Manage":managerScreen();break;case "Compare":compareScreen();break;case "Emulate":emulationScreen();break;case "Patrol":patrolScreen();break;case "Logs":logsScreen();break;default:scanScreen();}
        setContentView(root);
    }
    void scanScreen(){
        heading(body,"Read NFC tag");note(body,"Tap Scan, then hold one tag near the phone. Hardware ID (UID) is read from the NFC controller, not an NDEF record.");
        button(body,"Scan tag",()->arm(new Request("scan",null,false)),true);button(body,"Cancel scan",()->cancelScan(true),false);
        locationControls();
        if(last!=null){gap(body,6);heading(body,TagSnapshot.visible(last.uid));note(body,"Hardware ID (UID)");panelText(body,last.summary());
            button(body,"Save this tag as backup",()->savePrompt(last),true);
            button(body,"Open Tag Manager",()->{go("Manage");arm(new Request("manager",null,false));},false);
            button(body,"Use as Tag A",()->{compare[0]=last;go("Compare");},false);
            button(body,"Use as Tag B",()->{compare[1]=last;go("Compare");},false);
        }
        note(body,"Physical memory outside standard NDEF, protected sectors, passwords, and factory settings are not copied. A chip may expose a UID without exposing NDEF data.");
    }
    void backupsScreen(){
        heading(body,"Saved NFC backups");note(body,"Backups stay on this phone. Export a JSON copy before uninstalling. Stored hardware UID is reference metadata.");
        if(!storageError.isEmpty())panelText(body,storageError);
        button(body,"Import backup JSON (native or web)",this::importFile,false);
        button(body,"Scan original tag",()->{go("Scan");arm(new Request("scan",null,false));},true);
        if(backups.isEmpty())note(body,"No saved backups.");
        for(TagSnapshot t:backups){
            button(body,(t==selected?"✓ ":"")+t.name+"\n"+TagSnapshot.visible(t.uid),()->{selected=t;render();},t==selected);
        }
        if(selected!=null&&backups.contains(selected)){
            heading(body,selected.name);panelText(body,selected.summary());
            button(body,"Restore NDEF to replacement",()->{writeSnapshot=selected;go("Write");},true);
            button(body,"Export selected backup JSON",()->{try{exportFile(selected.toJson().toString(2),"zak-nfc-backup.json");}catch(Exception e){setStatus(e.getMessage());}},false);
            button(body,"Compare as Tag A",()->{compare[0]=selected;go("Compare");},false);
            button(body,"Compare as Tag B",()->{compare[1]=selected;go("Compare");},false);
            button(body,"Delete selected backup",()->new AlertDialog.Builder(this).setTitle("Delete backup?").setMessage("This removes the local copy. Export it first if needed.").setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{TagSnapshot old=selected;int i=backups.indexOf(old);backups.remove(old);if(persistBackups()){selected=null;setStatus("Backup deleted.");}else backups.add(i,old);render();}).show(),false);
        }
    }
    void chooseBackup(String title,java.util.function.Consumer<TagSnapshot> accept){
        if(backups.isEmpty()){setStatus("Scan and save a tag first.");return;}
        String[] names=new String[backups.size()];for(int i=0;i<names.length;i++)names[i]=backups.get(i).name+" • "+TagSnapshot.visible(backups.get(i).uid);
        new AlertDialog.Builder(this).setTitle(title).setItems(names,(d,i)->accept.accept(backups.get(i))).setNegativeButton("Cancel",null).show();
    }
    void savePrompt(TagSnapshot t){
        if(t==null)return;EditText e=new EditText(this);e.setSingleLine(true);e.setText(t.name);e.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle("Name this backup").setView(e).setNegativeButton("Cancel",null)
          .setPositiveButton("Save",(d,w)->{String name=e.getText().toString().trim();saveSnapshot(t,name.isEmpty()?"NFC tag":name);}).show();
    }
    void saveSnapshot(TagSnapshot t,String name){
        if(!storageError.isEmpty()){setStatus("Backup store cannot be modified until recovered.");return;}
        if(backups.size()>=200){setStatus("Backup limit reached. Export and remove unused backups first.");return;}
        TagSnapshot copy=new TagSnapshot(name.length()>100?name.substring(0,100):name,t.uid,t.captured,t.ndefType,t.tech,t.maxBytes,t.writable,t.ndef,t.origin);
        copy.chipInfo=t.chipInfo;copy.scanLocation=t.scanLocation;copy.locationStatus=t.locationStatus;
        backups.add(0,copy);if(persistBackups()){selected=copy;setStatus("Backup saved: "+copy.name);diag("BACKUP_SAVE","records="+copy.records().length+"; UID available="+!copy.uid.isEmpty());}else backups.remove(copy);
        render();
    }
    // Tag Manager is deliberately separate from backup restoration, emulation and patrol.
    TagSnapshot managerTag;
    final List<NdefRecord> managerDraft=new ArrayList<>();
    static final class ManagerAction {
        final String operation;
        final TagSnapshot original;
        final byte[] message,current,next;
        ManagerAction(String op,TagSnapshot original,byte[] message,byte[] current,byte[] next){
            this.operation=op;this.original=original;this.message=message;this.current=current;this.next=next;
        }
        void clearSecrets(){if(current!=null)Arrays.fill(current,(byte)0);if(next!=null)Arrays.fill(next,(byte)0);}
    }
    SharedPreferences personalTags(){return getSharedPreferences("personal_test_tags",MODE_PRIVATE);}
    static String digest(byte[] data){
        try{return TagSnapshot.hex(java.security.MessageDigest.getInstance("SHA-256").digest(data==null?new byte[0]:data));}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    boolean enrolled(TagSnapshot t){
        return t!=null&&!TagSnapshot.norm(t.uid).isEmpty()&&personalTags().getString("data:"+TagSnapshot.norm(t.uid),"").equals(digest(t.ndef));
    }
    boolean provisionedPassword(TagSnapshot t){return personalTags().getBoolean("pwd:"+TagSnapshot.norm(t.uid),false);}
    void rememberPersonal(TagSnapshot t,byte[] bytes,Boolean passwordState) throws IOException{
        String id=TagSnapshot.norm(t.uid);
        SharedPreferences.Editor e=personalTags().edit().putString("data:"+id,digest(bytes));
        if(passwordState!=null)e.putBoolean("pwd:"+id,passwordState);
        if(!e.commit())throw new IOException("Local registration could not be saved");
    }
    static boolean blank(NdefMessage m){
        if(m==null)return true;
        for(NdefRecord r:m.getRecords())if(r.getTnf()!=NdefRecord.TNF_EMPTY)return false;
        return true;
    }
    static boolean blankSnapshot(TagSnapshot t){
        if(t==null||!Boolean.TRUE.equals(t.writable)||t.ndefType.contains("failed")||t.ndefType.contains("Unavailable"))return false;
        try{return blank(t.ndef==null?null:new NdefMessage(t.ndef));}catch(Exception e){return false;}
    }
    NtagProfile.Config managerConfig(TagSnapshot t){return t==null||t.liveChip==null?null:t.liveChip.config;}
    boolean canManageSettings(TagSnapshot t){
        return hardwareReason(t)==ManagerAvailability.Reason.READY;
    }
    void loadManager(TagSnapshot t){
        managerTag=t;managerDraft.clear();
        if(t!=null)for(NdefRecord r:t.records())if(r.getTnf()!=NdefRecord.TNF_EMPTY)managerDraft.add(r);
    }
    boolean previouslyEnrolled(TagSnapshot t){
        return t!=null&&!TagSnapshot.norm(t.uid).isEmpty()&&personalTags().contains("data:"+TagSnapshot.norm(t.uid));
    }
    boolean knownNtag(TagSnapshot t){return t!=null&&t.liveChip!=null&&t.liveChip.profile!=null;}
    ManagerAvailability.Reason registrationReason(TagSnapshot t){
        return ManagerAvailability.registration(t!=null,t!=null&&!TagSnapshot.norm(t.uid).isEmpty(),enrolled(t),blankSnapshot(t),knownNtag(t),managerConfig(t));
    }
    ManagerAvailability.Reason hardwareReason(TagSnapshot t){
        return ManagerAvailability.hardware(t!=null,enrolled(t),previouslyEnrolled(t),knownNtag(t),managerConfig(t),t!=null&&provisionedPassword(t));
    }
    ManagerAvailability.Reason contentReason(TagSnapshot t){
        return ManagerAvailability.content(t!=null,enrolled(t),previouslyEnrolled(t),t!=null&&Boolean.TRUE.equals(t.writable),managerConfig(t),t!=null&&provisionedPassword(t));
    }
    boolean hasBackup(TagSnapshot t){
        if(t==null||t.ndef==null||TagSnapshot.norm(t.uid).isEmpty())return false;
        for(TagSnapshot b:backups)if(TagSnapshot.norm(t.uid).equals(TagSnapshot.norm(b.uid))&&Arrays.equals(t.ndef,b.ndef))return true;
        return false;
    }
    ManagerAvailability.Reason passwordVerifyReason(TagSnapshot t){
        return ManagerAvailability.verifyPassword(t!=null,t!=null&&!TagSnapshot.norm(t.uid).isEmpty(),knownNtag(t),managerConfig(t));
    }
    ManagerAvailability.Reason existingPasswordReason(TagSnapshot t){
        return ManagerAvailability.existingPassword(passwordVerifyReason(t),managerConfig(t),previouslyEnrolled(t),hasBackup(t));
    }
    ManagerAvailability.Reason effectivePasswordChangeReason(TagSnapshot t){
        ManagerAvailability.Reason managed=ManagerAvailability.option(hardwareReason(t),managerConfig(t),"password-change");
        return managed==ManagerAvailability.Reason.READY?managed:existingPasswordReason(t);
    }
    void option(LinearLayout l,String title,ManagerAvailability.Reason reason,Runnable action,boolean accent){
        boolean enabled=reason==ManagerAvailability.Reason.READY;
        Button b=btn(title,action,accent&&enabled);b.setEnabled(enabled);
        if(!enabled){b.setTextColor(MUTED);b.setBackgroundTintList(ColorStateList.valueOf(INSET));}
        add(l,b);
        if(!enabled)note(l,reason.message);
    }
    void hardwareOption(String title,String operation,ManagerAvailability.Reason hardware,NtagProfile.Config c){
        option(body,title,ManagerAvailability.option(hardware,c,operation),()->settingDialog(operation),false);
    }
    void managerScreen(){
        heading(body,"Tag Manager");
        button(body,"Scan tag for settings",()->arm(new Request("manager",null,false)),true);
        button(body,"Cancel",()->cancelScan(true),false);
        TagSnapshot t=managerTag;NtagProfile.Config c=managerConfig(t);
        boolean own=enrolled(t);
        ManagerAvailability.Reason hardware=hardwareReason(t),content=contentReason(t),registration=registrationReason(t);
        if(t==null)panelText(body,"No tag scanned. All controls appear below; scan to check availability.");
        else {
            panelText(body,"Personal test tag: "+(own?"Registered":previouslyEnrolled(t)?"Content changed":"Not registered")+
                "\nChip: "+(knownNtag(t)?t.liveChip.profile.model:"Not identified")+
                "\nWrite protection: "+(c==null?"Unknown":c.protectedMemory()?(c.readWriteProtection()?"Read + write password":"Write password enabled"):"Password disabled")+
                "\nConfiguration permanently locked: "+(c==null?"Unknown":c.configLocked()?"Yes":"No")+
                "\nNDEF writable: "+(t.writable==null?"Unknown":t.writable?"Yes":"No")+
                "\nHardware counter: "+(c==null?"Unknown":c.counterEnabled()?"Enabled":"Disabled"));
            button(body,"Save scan backup",()->savePrompt(t),false);
        }
        heading(body,"Password and write protection");
        hardwareOption("Enable password / write protection","password-enable",hardware,c);
        option(body,"Verify existing password",passwordVerifyReason(t),()->existingPasswordDialog("verify-password"),true);
        ManagerAvailability.Reason managedChange=ManagerAvailability.option(hardware,c,"password-change");
        ManagerAvailability.Reason existingChange=existingPasswordReason(t);
        boolean managedPassword=managedChange==ManagerAvailability.Reason.READY;
        ManagerAvailability.Reason change=managedPassword?managedChange:existingChange;
        option(body,"Change password (current + new)",change,()->{if(managedPassword)settingDialog("password-change");else existingPasswordDialog("owner-password-change");},false);
        option(body,"Remove write protection (current password)",change,()->{if(managedPassword)settingDialog("password-disable");else existingPasswordDialog("owner-password-disable");},false);
        note(body,"Verify an existing password without registering or erasing your tag. Password changes on eligible personal tags require the current password. Save a backup first. Permanent hardware locks cannot be undone. Passwords are not saved; there is no password recovery.");
        if(c!=null&&c.failedAttemptLimit()!=0)panelText(body,"WARNING: This chip has a limited password-attempt counter. Wrong passwords may permanently block access. Verify only if you are certain of the password.");
        heading(body,"Hardware counter");
        hardwareOption("Enable test-tag counter","counter-enable",hardware,c);
        hardwareOption("Disable test-tag counter","counter-disable",hardware,c);
        note(body,"The stored counter value is read-only. It counts reader activations, not verified visits.");
        heading(body,"Registration and formatting");
        option(body,"Register new blank personal test tag",registration,()->new AlertDialog.Builder(this).setTitle("Register a new blank tag?")
            .setMessage("Use only a new blank tag you own. Registered test tags can be edited from this phone. Existing credentials and nonblank tags cannot be registered.")
            .setNegativeButton("Cancel",null).setPositiveButton("Register",(d,w)->armManager(new ManagerAction("register",t,null,null,null))).show(),true);
        ManagerAvailability.Reason format=t==null?ManagerAvailability.Reason.NOT_SCANNED:own?ManagerAvailability.Reason.ALREADY_REGISTERED:"NDEF-formattable".equals(t.ndefType)?ManagerAvailability.Reason.READY:ManagerAvailability.Reason.NOT_FORMATTABLE;
        option(body,"Initialize new blank tag as NDEF",format,()->new AlertDialog.Builder(this).setTitle("Format an unused tag?")
            .setMessage("Only use a new blank tag you own. Formatting could erase data. Re-scan after formatting to verify it before registering.")
            .setNegativeButton("Cancel",null).setPositiveButton("Format",(d,w)->armManager(new ManagerAction("format",t,null,null,null))).show(),false);
        heading(body,"NDEF content editor");
        option(body,"Add record / choose format",content,()->recordDialog(-1),true);
        if(managerDraft.isEmpty())note(body,t==null?"Scan to show records.":"No NDEF records.");
        for(int j=0;j<managerDraft.size();j++){
            final int i=j;NdefRecord r=managerDraft.get(j);
            panelText(body,"Record "+(j+1)+" • "+new String(r.getType(),StandardCharsets.UTF_8)+"\n"+TagSnapshot.preview(r)+"\n"+r.getPayload().length+" payload bytes");
            option(body,"Edit record "+(j+1),content,()->recordDialog(i),false);
            option(body,"Remove record "+(j+1),content,()->{if(!busy){managerDraft.remove(i);render();}},false);
        }
        if(managerDraft.isEmpty())option(body,"Edit existing record",content==ManagerAvailability.Reason.READY?ManagerAvailability.Reason.NO_RECORD:content,()->{},false);
        byte[] draft=draftMessage();
        boolean changed=t!=null&&!Arrays.equals(t.ndef,draft)&&!(managerDraft.isEmpty()&&blankSnapshot(t));
        ManagerAvailability.Reason apply=ManagerAvailability.apply(content,t==null?-1:t.maxBytes,draft.length,changed);
        if(t!=null&&own)panelText(body,"Draft: "+draft.length+" / "+(t.maxBytes<0?"unknown":t.maxBytes)+" bytes. Not written until Apply.");
        option(body,"Discard draft changes",content==ManagerAvailability.Reason.READY&&!changed?ManagerAvailability.Reason.NO_DRAFT_CHANGE:content,()->{loadManager(t);render();},false);
        option(body,"Apply NDEF changes to this tag",apply,()->{
            if(busy)return;byte[] message=draftMessage();
            if(t.maxBytes<0||message.length>t.maxBytes){setStatus("Draft exceeds tag capacity or capacity is unknown.");return;}
            new AlertDialog.Builder(this).setTitle("Write edited NDEF?")
                .setMessage("This replaces the NDEF message on this registered test tag only. Save a backup first if needed.")
                .setNegativeButton("Cancel",null).setPositiveButton("Apply",(d,w)->armManager(new ManagerAction("content",t,message,null,null))).show();
        },true);
        if(t!=null){
            heading(body,"Chip details (read-only)");
            panelText(body,"Hardware ID (UID): "+TagSnapshot.visible(t.uid)+"\nFormat: "+t.ndefType+"\nNDEF capacity: "+(t.maxBytes>=0?t.maxBytes+" bytes":"Unavailable"));
            panelText(body,t.chipSummary());
            note(body,"UID, counter value, lock bits and factory settings cannot be edited in this app.");
            heading(body,"Scan location");panelText(body,t.locationSummary());
        }
    }
    void managerDiagnostic(TagSnapshot t){
        NtagProfile.Config c=managerConfig(t);
        String model=knownNtag(t)?t.liveChip.profile.model:"unknown";
        // Fixed categories only; never export UID, NDEF payload, GPS coordinates, password or counter value.
        diag("MANAGER_CAPABILITIES","version=0.1.5; chip="+model+
            "; configReadable="+(c!=null)+"; password="+(c==null?"unknown":c.protectedMemory()?(c.readWriteProtection()?"read_write":"write_only"):"off")+
            "; configLocked="+(c==null?"unknown":c.configLocked())+
            "; counterEnabled="+(c==null?"unknown":c.counterEnabled())+
            "; writable="+(t.writable==null?"unknown":t.writable)+
            "; records="+t.records().length+"; capacity="+t.maxBytes+
            "; registration="+registrationReason(t).name()+"; chipSettings="+hardwareReason(t).name()+"; ndefEditor="+contentReason(t).name()+
            "; enablePassword="+ManagerAvailability.option(hardwareReason(t),c,"password-enable").name()+
            "; changePassword="+effectivePasswordChangeReason(t).name()+
            "; removeProtection="+effectivePasswordChangeReason(t).name()+
            "; verifyExistingPassword="+passwordVerifyReason(t).name()+"; existingPasswordChanges="+existingPasswordReason(t).name()+
            "; readWriteProtected="+(c==null?"unknown":c.readWriteProtection())+
            "; counterPasswordProtected="+(c==null?"unknown":c.counterProtected())+
            "; passwordAttemptLimit="+(c==null?"unknown":c.failedAttemptLimit())+
            "; mirrorActive="+(c==null?"unknown":c.mirrorActive())+
            "; standardWriteProtectionScope="+(c==null?"unknown":c.auth0==4));
    }
    static final String[] RECORD_KINDS={"Website (HTTP/HTTPS)","Plain text","Email address","Telephone number","SMS URI","Location (geo URI)","JSON (application/json)"};
    static int recordKind(NdefRecord r){
        if(r.getTnf()==NdefRecord.TNF_WELL_KNOWN&&Arrays.equals(r.getType(),NdefRecord.RTD_TEXT))return 1;
        if(r.getTnf()==NdefRecord.TNF_MIME_MEDIA&&"application/json".equals(new String(r.getType(),StandardCharsets.US_ASCII)))return 6;
        android.net.Uri u=r.toUri();String scheme=u==null?"":u.getScheme();
        if("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme))return 0;
        if("mailto".equalsIgnoreCase(scheme))return 2;if("tel".equalsIgnoreCase(scheme))return 3;
        if("sms".equalsIgnoreCase(scheme))return 4;if("geo".equalsIgnoreCase(scheme))return 5;
        return -1;
    }
    static NdefRecord createRecord(int kind,String value)throws Exception{
        String v=value.trim();
        if(v.isEmpty())throw new Exception("Enter a value");
        if(v.length()>4096)throw new Exception("Record too long");
        switch(kind){
            case 0:
                android.net.Uri uri=android.net.Uri.parse(v);
                if(!("https".equalsIgnoreCase(uri.getScheme())||"http".equalsIgnoreCase(uri.getScheme()))||uri.getHost()==null)throw new Exception("Enter a full HTTP or HTTPS website");
                return NdefRecord.createUri(uri);
            case 1:return NdefRecord.createTextRecord("en",value);
            case 2:return NdefRecord.createUri(v.startsWith("mailto:")?v:"mailto:"+v);
            case 3:return NdefRecord.createUri(v.startsWith("tel:")?v:"tel:"+v);
            case 4:return NdefRecord.createUri(v.startsWith("sms:")?v:"sms:"+v);
            case 5:return NdefRecord.createUri(v.startsWith("geo:")?v:"geo:"+v);
            case 6:JSONTokener tokener=new JSONTokener(v);tokener.nextValue();if(tokener.nextClean()!=0)throw new Exception("Invalid JSON");return NdefRecord.createMime("application/json",v.getBytes(StandardCharsets.UTF_8));
            default:throw new Exception("Choose a supported record type");
        }
    }
    byte[] draftMessage(){
        NdefRecord[] records=managerDraft.isEmpty()?new NdefRecord[]{new NdefRecord(NdefRecord.TNF_EMPTY,new byte[0],new byte[0],new byte[0])}:managerDraft.toArray(new NdefRecord[0]);
        return new NdefMessage(records).toByteArray();
    }
    void recordDialog(int index){
        if(busy||managerTag==null||!enrolled(managerTag))return;
        LinearLayout form=column();form.setPadding(dp(16),dp(8),dp(16),dp(8));
        Spinner type=new Spinner(this);type.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,RECORD_KINDS));add(form,type);
        String initial="";
        if(index>=0){NdefRecord r=managerDraft.get(index);int k=recordKind(r);type.setSelection(k<0?1:k);if(k>=0)initial=TagSnapshot.preview(r);else note(form,"Unknown record type. Editing replaces it with the selected standard format.");}
        EditText value=input(form,"Enter record value",initial,true);
        note(form,"Location example: geo:37.0,-120.0. Website: https://example.com");
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle(index<0?"Add NDEF record":"Edit NDEF record").setView(form)
            .setNegativeButton("Cancel",null).setPositiveButton("Save draft",null).create();
        dlg.setOnShowListener(v->dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
            try{NdefRecord r=createRecord(type.getSelectedItemPosition(),value.getText().toString());if(index<0)managerDraft.add(r);else managerDraft.set(index,r);dlg.dismiss();render();}
            catch(Exception e){value.setError(e.getMessage());}
        }));dlg.show();
    }
    static byte[] parsePassword(String value)throws Exception{
        if(!value.matches("[0-9a-fA-F]{8}"))throw new Exception("Use exactly 8 hexadecimal characters (4 bytes)");
        byte[] p=new byte[4];for(int i=0;i<4;i++)p[i]=(byte)Integer.parseInt(value.substring(i*2,i*2+2),16);return p;
    }
    void settingDialog(String op){
        if(busy||!canManageSettings(managerTag))return;
        TagSnapshot t=managerTag;NtagProfile.Config c=managerConfig(t);
        LinearLayout form=column();form.setPadding(dp(16),dp(8),dp(16),dp(8));
        note(form,op.startsWith("counter")?"Changes whether the personal tag increments its counter. Existing count cannot be reset or edited.":"Password protects writes to this personal tag. It does not encrypt data. Keep the password; the app does not store it.");
        EditText current=c.protectedMemory()?input(form,"Current password (8 hex digits)","",false):null;
        EditText next=op.equals("password-enable")||op.equals("password-change")?input(form,"New password (8 hex digits)","",false):null;
        EditText confirm=next==null?null:input(form,"Repeat new password","",false);
        for(EditText e:new EditText[]{current,next,confirm})if(e!=null){e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);}
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Confirm "+op.replace('-',' ')).setView(form).setNegativeButton("Cancel",null).setPositiveButton("Apply",null).create();
        dlg.setOnShowListener(v->dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
            byte[] old=null,n=null;
            try{
                if(current!=null)old=parsePassword(current.getText().toString());
                if(next!=null){String p=next.getText().toString();if(!p.equalsIgnoreCase(confirm.getText().toString()))throw new Exception("New passwords do not match");n=parsePassword(p);
                    if(p.equalsIgnoreCase("FFFFFFFF")||p.equals("00000000"))throw new Exception("Choose a non-default password");}
                dlg.dismiss();armManager(new ManagerAction(op,t,null,old,n));
            }catch(Exception e){if(old!=null)Arrays.fill(old,(byte)0);if(n!=null)Arrays.fill(n,(byte)0);setStatus(e.getMessage());if(next!=null)next.setError(e.getMessage());else if(current!=null)current.setError(e.getMessage());}
        }));dlg.show();
    }
    void existingPasswordDialog(String operation){
        TagSnapshot t=managerTag;
        boolean verify="verify-password".equals(operation),change="owner-password-change".equals(operation);
        ManagerAvailability.Reason reason=verify?passwordVerifyReason(t):existingPasswordReason(t);
        if(busy||reason!=ManagerAvailability.Reason.READY){setStatus(reason.message);return;}
        NtagProfile.Config c=managerConfig(t);
        LinearLayout form=column();form.setPadding(dp(16),dp(8),dp(16),dp(8));
        note(form,verify?"One check of the existing password. No password or data will be written. This does not unlock a future NFC session.":change?"Changes this personal tag's password only. Keep the new password safe; there is no recovery.":"Disables write-password enforcement on this personal tag. It does not reverse permanent memory locks or erase the previous password bytes.");
        if(c.failedAttemptLimit()!=0)panelText(form,"IRREVERSIBLE LOCKOUT WARNING: Incorrect passwords can permanently block access. Only continue if certain of the current password. No automatic retry.");
        note(form,"Enter exactly 8 hexadecimal characters representing the original 4-byte password. Do not guess. Passwords are not retained or exported.");
        EditText current=input(form,"Current password (8 hex digits)","",false);
        EditText repeat=input(form,"Repeat current password","",false);
        EditText next=change?input(form,"New password (8 hex digits)","",false):null;
        EditText confirm=change?input(form,"Repeat new password","",false):null;
        for(EditText e:new EditText[]{current,repeat,next,confirm})if(e!=null){
            e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(8)});
        }
        CheckBox owner=new CheckBox(this);owner.setText("I own this personal tag and know its current password.");owner.setTextColor(TEXT);add(form,owner);
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle(verify?"Verify known password":change?"Change existing password":"Remove existing write protection")
            .setView(scroll).setNegativeButton("Cancel",null).setPositiveButton(verify?"Verify once":"Confirm",null).create();
        dlg.setOnShowListener(v->{
            dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            Button apply=dlg.getButton(AlertDialog.BUTTON_POSITIVE);apply.setEnabled(false);
            owner.setOnCheckedChangeListener((b,checked)->apply.setEnabled(checked));
            apply.setOnClickListener(b->{
                byte[] old=null,n=null;
                try{
                    if(!owner.isChecked())throw new Exception("Confirm ownership first");
                    String entered=current.getText().toString();
                    if(!entered.equalsIgnoreCase(repeat.getText().toString()))throw new Exception("Current password entries differ");
                    old=parsePassword(entered);
                    if(change){String p=next.getText().toString();if(!p.equalsIgnoreCase(confirm.getText().toString()))throw new Exception("New passwords differ");n=parsePassword(p);
                        if(p.equalsIgnoreCase("FFFFFFFF")||p.equals("00000000"))throw new Exception("Choose a non-default password");}
                    current.setText("");repeat.setText("");if(next!=null){next.setText("");confirm.setText("");}
                    dlg.dismiss();armManager(new ManagerAction(operation,t,null,old,n));
                }catch(Exception e){
                    if(old!=null)Arrays.fill(old,(byte)0);if(n!=null)Arrays.fill(n,(byte)0);
                    current.setError(e.getMessage());
                }
            });
        });
        dlg.setOnDismissListener(d->{current.setText("");repeat.setText("");if(next!=null){next.setText("");confirm.setText("");}});
        dlg.show();
    }
    void armManager(ManagerAction action){
        if(busy||!resumed||adapter==null||!adapter.isEnabled()){action.clearSecrets();setStatus("Enable NFC and wait for the current operation.");return;}
        Request r=new Request("manage-action",null,false);r.managerAction=action;arm(r);
    }
    void validateSameTag(Tag tag,TagSnapshot t)throws IOException{
        if(t==null||TagSnapshot.norm(t.uid).isEmpty()||!TagSnapshot.norm(t.uid).equals(TagSnapshot.norm(TagSnapshot.hex(tag.getId()))))throw new IOException("Different tag detected; no changes made");
    }
    String performManager(Tag tag,ManagerAction a)throws Exception{
        TagSnapshot t=a.original;validateSameTag(tag,t);
        if("verify-password".equals(a.operation)){
            if(passwordVerifyReason(t)!=ManagerAvailability.Reason.READY)throw new IOException("Password verification unavailable");
            NtagInspector.verifyKnownPassword(tag,managerConfig(t),a.current);
            return "Current password accepted. No settings or NDEF content were written. Authentication ends when the tag leaves the field.";
        }
        if("owner-password-change".equals(a.operation)||"owner-password-disable".equals(a.operation)){
            if(existingPasswordReason(t)!=ManagerAvailability.Reason.READY)throw new IOException("Existing password settings unavailable");
            NtagInspector.changeExistingPassword(tag,managerConfig(t),a.operation,a.current,a.next);
            return "owner-password-change".equals(a.operation)?"New password accepted. Other chip settings unchanged. Scan again.":"Write-password protection disabled. Permanent locks, counter settings and NDEF content were not changed. Scan again.";
        }
        if("format".equals(a.operation)){
            NdefFormatable f=NdefFormatable.get(tag);
            if(f==null||Ndef.get(tag)!=null)throw new IOException("Tag is not unformatted; no changes made");
            f.connect();try{f.format(new NdefMessage(new NdefRecord(NdefRecord.TNF_EMPTY,new byte[0],new byte[0],new byte[0])));}finally{f.close();}
            return "Format attempted. Scan again to confirm blank NDEF before registration.";
        }
        Ndef n=Ndef.get(tag);if(n==null)throw new IOException("NDEF access unavailable");
        byte[] live;
        n.connect();
        try{
            NdefMessage m=n.getNdefMessage();live=m==null?null:m.toByteArray();
            if(!Arrays.equals(t.ndef,live))throw new IOException("Tag contents changed; scan again");
            if("register".equals(a.operation)){
                if(!n.isWritable()||!blank(m))throw new IOException("Only new blank writable tags may be registered");
            }else if(!enrolled(t))throw new IOException("Tag is not registered or its content has changed");
            if("content".equals(a.operation)){
                if(!n.isWritable()||provisionedPassword(t))throw new IOException("Tag is not writable or write protected");
                if(a.message==null||a.message.length>n.getMaxSize())throw new IOException("NDEF exceeds capacity");
                n.writeNdefMessage(new NdefMessage(a.message));
                NdefMessage after=n.getNdefMessage();
                if(after==null||!Arrays.equals(a.message,after.toByteArray()))throw new IOException("Write readback differs; inspect tag before retry");
                rememberPersonal(t,a.message,null);return "NDEF changes written and verified. Scan again to refresh settings.";
            }
        }finally{n.close();}
        if("register".equals(a.operation)){
            NtagInspector.Info info=NtagInspector.inspect(tag);
            if(info.profile!=null&&(info.config==null||info.config.protectedMemory()||!info.config.basicPersonalSettings()))throw new IOException("Chip settings are unavailable or restricted; not registered");
            rememberPersonal(t,live,false);return "Blank personal test tag registered. Scan again to edit.";
        }
        if(!canManageSettings(t))throw new IOException("Settings are not available for this personal test tag");
        NtagInspector.changePersonalSetting(tag,managerConfig(t),a.operation,a.current,a.next);
        if("password-enable".equals(a.operation)||"password-disable".equals(a.operation))
            rememberPersonal(t,live,"password-enable".equals(a.operation));
        return "Requested setting applied. Scan again to confirm live chip state.";
    }

    void writeScreen(){
        heading(body,"Write or restore NDEF");note(body,"Only blank, writable tags are accepted. The new tag retains its own hardware ID. Read back and compare after writing.");
        button(body,"Choose saved backup",()->chooseBackup("Select source",s->{writeSnapshot=s;render();}),true);
        if(writeSnapshot!=null){panelText(body,writeSnapshot.name+"\nSource Hardware ID (UID): "+TagSnapshot.visible(writeSnapshot.uid)+"\nNDEF: "+(writeSnapshot.ndef==null?"Unavailable":writeSnapshot.ndef.length+" bytes"));
            button(body,"Write to blank formatted tag",()->startWrite(writeSnapshot,false),true);
            button(body,"Format & write a new compatible unformatted tag",()->new AlertDialog.Builder(this).setTitle("Format and write?").setMessage("Use only a new blank tag you own. Formatting may change its existing data. Keep the original away.").setPositiveButton("Continue",(d,w)->startWrite(writeSnapshot,true)).setNegativeButton("Cancel",null).show(),false);
            button(body,"Use source as Compare A",()->{compare[0]=writeSnapshot;go("Compare");},false);
        }
        button(body,"Cancel operation",()->cancelScan(true),false);
        gap(body,12);heading(body,"Create test NDEF data");
        Spinner kind=new Spinner(this);String[] kinds={"Plain text","URL","JSON (custom MIME)","Patrol checkpoint JSON"};ArrayAdapter<String> choices=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,kinds);kind.setAdapter(choices);add(body,kind);
        EditText text=input(body,"Text / URL / JSON / checkpoint ID","",true);
        button(body,"Prepare test record",()->{
            try{
                String value=text.getText().toString();if(value.trim().isEmpty())throw new Exception("Enter data first.");
                NdefRecord r;int k=kind.getSelectedItemPosition();
                if(k==0)r=NdefRecord.createTextRecord("en",value);
                else if(k==1){android.net.Uri uri=android.net.Uri.parse(value);if(uri.getScheme()==null)throw new Exception("Enter a full URL.");r=NdefRecord.createUri(uri);}
                else if(k==2){new JSONObject(value);r=NdefRecord.createMime("application/json",value.getBytes(StandardCharsets.UTF_8));}
                else {JSONObject o=new JSONObject().put("app","ZAK_PATROL_TEST").put("type","patrol_stop").put("tagId",value).put("version",1);r=NdefRecord.createMime("application/json",o.toString().getBytes(StandardCharsets.UTF_8));}
                byte[] bytes=new NdefMessage(r).toByteArray();writeSnapshot=new TagSnapshot("Created test NDEF","",Instant.now().toString(),"NDEF",new String[0],-1,null,bytes,"Created test");setStatus("Prepared "+bytes.length+" NDEF bytes.");render();
            }catch(Exception ex){setStatus("Cannot prepare: "+ex.getMessage());}
        },false);
    }
    void startWrite(TagSnapshot s,boolean format){
        if(s==null||s.ndef==null||s.records().length==0){setStatus("Selected tag contains no transferable NDEF message.");return;}
        arm(new Request("write",s,format));
    }
    void compareScreen(){
        heading(body,"Side-by-side comparison");note(body,"Hardware UID and NDEF contents are independent comparisons.");
        LinearLayout controls=row();
        for(int i=0;i<2;i++){final int n=i;LinearLayout c=column();c.setPadding(dp(4),0,dp(4),0);heading(c,"Tag "+sides[i]);button(c,"Scan",()->arm(new Request("compare"+n,null,false)),true);button(c,"Load backup",()->chooseBackup("Tag "+sides[n],t->{compare[n]=t;comparisonDiagnostic();render();}),false);controls.addView(c,new LinearLayout.LayoutParams(0,-2,1));}add(body,controls);
        button(body,"Clear comparison",()->{if(busy)return;cancelScan(false);compare[0]=null;compare[1]=null;setStatus("Comparison cleared.");render();},false);
        TagSnapshot a=compare[0],b=compare[1];
        if(a!=null&&b!=null){
            String uid=uidResult(a,b), data=dataResult(a,b);
            panelText(body,"Hardware ID (UID): "+uid+"\nNDEF message: "+data+"\nMatching NDEF does not prove identical hardware.");
        }else note(body,"Load or scan both tags to compare.");
        compareRow("Field", "Tag A", "Tag B",false);
        compareRow("Hardware ID (UID)",a==null?"—":TagSnapshot.visible(a.uid),b==null?"—":TagSnapshot.visible(b.uid),a!=null&&b!=null&&"Different".equals(uidResult(a,b)));
        if(a!=null&&b!=null&&"Match".equals(uidResult(a,b))&&a.chipInfo!=null&&b.chipInfo!=null&&a.chipInfo.has("counter")&&b.chipInfo.has("counter"))note(body,"Counter difference (B − A): "+(b.chipInfo.optInt("counter")-a.chipInfo.optInt("counter")));
        compareRow("Chip / counter",a==null?"—":a.chipSummary(),b==null?"—":b.chipSummary(),false);
        compareRow("Scan location",a==null?"—":a.locationSummary(),b==null?"—":b.locationSummary(),false);
        compareRow("Name",a==null?"—":a.name,b==null?"—":b.name,false);
        compareRow("Tech / format",a==null?"—":a.ndefType,b==null?"—":b.ndefType,false);
        compareRow("Capacity",a==null||a.maxBytes<0?"—":a.maxBytes+" bytes",b==null||b.maxBytes<0?"—":b.maxBytes+" bytes",a!=null&&b!=null&&a.maxBytes!=b.maxBytes);
        compareRow("Writable",a==null||a.writable==null?"—":a.writable.toString(),b==null||b.writable==null?"—":b.writable.toString(),false);
        compareRow("NDEF bytes",a==null||a.ndef==null?"—":""+a.ndef.length,b==null||b.ndef==null?"—":""+b.ndef.length,a!=null&&b!=null&&!Arrays.equals(a.ndef,b.ndef));
        NdefRecord[] ar=a==null?new NdefRecord[0]:a.records(),br=b==null?new NdefRecord[0]:b.records();
        compareRow("Record count",a==null?"—":""+ar.length,b==null?"—":""+br.length,a!=null&&b!=null&&ar.length!=br.length);
        for(int i=0;i<Math.max(ar.length,br.length);i++){
            NdefRecord x=i<ar.length?ar[i]:null,y=i<br.length?br[i]:null;
            compareRow("Record "+(i+1),x==null?"—":"TNF "+x.getTnf(),y==null?"—":"TNF "+y.getTnf(),x==null||y==null||x.getTnf()!=y.getTnf());
            compareRow("Record type",x==null?"—":new String(x.getType(),StandardCharsets.UTF_8),y==null?"—":new String(y.getType(),StandardCharsets.UTF_8),x==null||y==null||!Arrays.equals(x.getType(),y.getType()));
            compareRow("NDEF Record ID",x==null?"—":TagSnapshot.hex(x.getId()),y==null?"—":TagSnapshot.hex(y.getId()),x==null||y==null||!Arrays.equals(x.getId(),y.getId()));
            compareRow("Decoded",x==null?"—":TagSnapshot.preview(x),y==null?"—":TagSnapshot.preview(y),x==null||y==null||!Objects.equals(TagSnapshot.preview(x),TagSnapshot.preview(y)));
            compareRow("Raw payload (hex)",x==null?"—":TagSnapshot.hex(x.getPayload()),y==null?"—":TagSnapshot.hex(y.getPayload()),x==null||y==null||!Arrays.equals(x.getPayload(),y.getPayload()));
        }
    }
    void compareRow(String field,String a,String b,boolean different){
        LinearLayout line=row();line.setPadding(dp(5),dp(3),dp(5),dp(3));line.setBackground(rounded(different?0xff483425:PANEL,5));
        String[] arr={field,a,b};float[] widths={0.85f,1f,1f};
        for(int i=0;i<3;i++){TextView t=label(arr[i],12,different&&i==0?WARN:TEXT);t.setPadding(dp(3),dp(5),dp(3),dp(5));t.setTextIsSelectable(i!=0);t.setBreakStrategy(0);line.addView(t,new LinearLayout.LayoutParams(0,-2,widths[i]));}add(body,line);gap(body,2);
    }
    static String uidResult(TagSnapshot a,TagSnapshot b){String u=TagSnapshot.norm(a.uid),v=TagSnapshot.norm(b.uid);return u.isEmpty()||v.isEmpty()?"Unavailable":u.equals(v)?"Match":"Different";}
    static String dataResult(TagSnapshot a,TagSnapshot b){return a.ndef==null||b.ndef==null?"Unavailable":Arrays.equals(a.ndef,b.ndef)?"Exact byte match":"Different";}
    void comparisonDiagnostic(){if(compare[0]!=null&&compare[1]!=null)diag("COMPARE","UID: "+uidResult(compare[0],compare[1])+"; NDEF: "+dataResult(compare[0],compare[1]));}
    boolean isEmulationActive(){return emulating&&NdefEmulationService.active()&&resumed;}
    String emulationBanner(){
        if(emulationRequested==null)return "Emulation stopped.";
        return isEmulationActive()?"Ready to emulate: "+emulationRequested.name:
            "Emulation paused — it resumes when this app returns to the foreground.";
    }
    String emulationDetailText(){
        EmulationTelemetry.Snapshot t=NdefEmulationService.snapshot();
        String mode=isEmulationActive()?"READY — keep screen unlocked":emulationRequested!=null?"PAUSED — no data being served":"STOPPED";
        String reader=t.selected?"Reader selected NDEF application":t.completed>0?"Reader session ended; NDEF served":t.commands>0?"Reader commands received; no active selection":"Waiting for reader";
        return "HCE hardware support: "+(supportsHce()?"Available":"Unavailable")+
          "\nMode: "+mode+"\nReader: "+reader+
          "\nReader commands: "+t.commands+"\nNDEF application selections: "+t.selections+
          "\nPayload bytes served to current reader: "+t.uniqueBytes+" / "+t.length+
          "\nComplete NDEF reads: "+t.completed+"\nReader disconnects: "+t.disconnects;
    }
    final Runnable hceRefresh=new Runnable(){public void run(){
        if(!resumed||!"Emulate".equals(tab)||emulationRequested==null)return;
        if(emulationDetails!=null)emulationDetails.setText(emulationDetailText());
        EmulationTelemetry.Snapshot t=NdefEmulationService.snapshot();
        if(t.completed>lastLoggedReads){diag("HCE_READ","Complete NDEF reads="+t.completed+"; message bytes="+t.length);lastLoggedReads=t.completed;}
        handler.postDelayed(this,500);
    }};
    void emulationScreen(){
        heading(body,"NFC emulation");
        note(body,"Read-only NFC Forum Type 4 (ISO-DEP) test mode. The NFC controller, not this app, sets the RF hardware UID.");
        emulationDetails=panelText(body,emulationDetailText());
        handler.removeCallbacks(hceRefresh);
        if(emulationRequested!=null){
            note(body,"Selected test card: "+emulationRequested.name+"\nSaved Hardware ID (UID): "+(emulationRequested.uid.isEmpty()?"None — demo or unavailable":emulationRequested.uid)+" (reference only, not transmitted)");
            button(body,"Stop emulation",()->{stopEmulation(true);render();},true);
            if(!isEmulationActive()&&resumed)button(body,"Resume emulation",this::activateRequested,false);
            note(body,"A ready indicator means Android accepted the HCE service. A complete read confirms all NDEF payload bytes were served to an external compatible reader. Use a second NFC phone or reader.");
            if(resumed)handler.post(hceRefresh);
            return;
        }
        button(body,"Start demo test card",()->{
            byte[] data=new NdefMessage(NdefRecord.createTextRecord("en","ZAK NFC TOOLS — DEMO TEST CARD")).toByteArray();
            startEmulation(new TagSnapshot("Demo test card","",Instant.now().toString(),"Type 4",new String[0],-1,false,data,"Demo"));
        },true);
        button(body,"Emulate saved NDEF message",()->chooseBackup("Choose an authorized test tag",this::askEmulate),false);
        note(body,"Emulation pauses when the app is not in the foreground and resumes on return. Stop ends the session. Only NDEF test data is served; no copied hardware UID, protected memory, or authentication.");
    }
    void askEmulate(TagSnapshot b){
        if(b.ndef==null){setStatus("No readable NDEF message to emulate.");return;}
        new AlertDialog.Builder(this).setTitle("Emulate NDEF test data?").setMessage("Selected: "+b.name+"\nSaved Hardware ID (UID): "+TagSnapshot.visible(b.uid)+"\nThe actual RF UID will be assigned by Android. Use only your own authorized test reader.").setNegativeButton("Cancel",null).setPositiveButton("Start",(d,w)->startEmulation(b)).show();
    }
    void startEmulation(TagSnapshot b){
        if(busy){setStatus("Wait for the running NFC operation.");return;}
        if(adapter==null||!adapter.isEnabled()||!supportsHce()){setStatus("NFC and host card emulation must be available and enabled.");return;}
        if(b.ndef==null||b.ndef.length==0||b.ndef.length>NdefEmulationService.MAX_FILE-2){setStatus("NDEF unavailable or exceeds emulation capacity (8190 bytes).");return;}
        cancelScan(false);stopEmulation(false);
        emulationRequested=b;hceFresh=true;lastLoggedReads=0;
        activateRequested();
    }
    void activateRequested(){
        TagSnapshot b=emulationRequested;
        if(b==null||!resumed||!"Emulate".equals(tab))return;
        if(isEmulationActive()){render();return;}
        try{
            if(adapter==null||!adapter.isEnabled()||!supportsHce())throw new Exception("Enable NFC and retry.");
            boolean preferred=CardEmulation.getInstance(adapter).setPreferredService(this,new ComponentName(this,NdefEmulationService.class));
            if(!preferred)throw new Exception("Android could not select the HCE service.");
            NdefEmulationService.activate(b.ndef,hceFresh);emulating=true;
            diag(hceFresh?"HCE_START":"HCE_RESUME","NDEF bytes="+b.ndef.length);hceFresh=false;
            setStatus(emulationBanner());render();
        }catch(Exception ex){
            stopEmulation(false);setStatus("Emulation unavailable: "+ex.getMessage());render();
        }
    }
    void suspendEmulation(){
        handler.removeCallbacks(hceRefresh);
        NdefEmulationService.deactivate();
        if(emulating&&adapter!=null)try{CardEmulation.getInstance(adapter).unsetPreferredService(this);}catch(Exception ignored){}
        if(emulating){diag("HCE_PAUSE","RF data off while app is paused");emulating=false;}
        if(emulationRequested!=null){setStatus("Emulation paused — it resumes when this app returns to the foreground.");if(emulationDetails!=null)emulationDetails.setText(emulationDetailText());}
    }
    void stopEmulation(boolean announce){
        boolean hadSession=emulationRequested!=null||emulating;
        suspendEmulation();emulationRequested=null;hceFresh=true;
        if(hadSession)diag("HCE_STOP","Session ended");
        if(announce||hadSession)setStatus("NFC emulation stopped.");
    }
    void patrolScreen(){
        heading(body,"Patrol test mode");note(body,"Mock login and locally recorded demo checkpoint scans only; not official timekeeping.");
        EditText officer=input(body,"Test officer",mockOfficer,false);EditText site=input(body,"Test site",shiftSite,false);
        button(body,"Clock in (test)",()->{mockOfficer=officer.getText().toString().trim();shiftSite=site.getText().toString().trim();if(mockOfficer.isEmpty()||shiftSite.isEmpty()){setStatus("Enter officer and site.");return;}shiftStarted=Instant.now().toString();patrolEvent("CLOCK_IN",null);setStatus("Test shift started.");render();},true);
        button(body,"Scan test checkpoint",()->{if(shiftStarted.isEmpty()){setStatus("Clock in first.");return;}arm(new Request("patrol",null,false));},false);
        button(body,"Clock out (test)",()->{if(!shiftStarted.isEmpty()){patrolEvent("CLOCK_OUT",null);shiftStarted="";setStatus("Test shift ended.");render();}},false);
        locationControls();
        note(body,shiftStarted.isEmpty()?"No test shift active":"Test shift: "+shiftSite+" • "+shiftStarted);
        if(!patrolLogs.isEmpty()){JSONObject event=patrolLogs.get(0);JSONObject loc=event.optJSONObject("scanLocation");if(loc!=null)panelText(body,String.format(Locale.US,"Last test event location: %.6f, %.6f (±%.1f m)",loc.optDouble("latitude"),loc.optDouble("longitude"),loc.optDouble("accuracyMeters")));else if(event.has("locationStatus"))panelText(body,event.optString("locationStatus"));}
        button(body,"Export test patrol logs",()->exportFile(new JSONArray(patrolLogs).toString(),"zak-nfc-patrol-test.json"),false);
    }
    void patrolEvent(String type,TagSnapshot tag){try{JSONObject o=new JSONObject().put("testOnly",true).put("event",type).put("time",Instant.now().toString()).put("officer",mockOfficer).put("site",shiftSite);if(tag!=null){o.put("hardwareUid",tag.uid).put("ndefRecords",tag.records().length).put("scanTime",tag.captured).put("locationStatus",tag.locationStatus);if(tag.scanLocation!=null)o.put("scanLocation",tag.scanLocation);}patrolLogs.add(0,o);if(patrolLogs.size()>200)patrolLogs.remove(patrolLogs.size()-1);
        getSharedPreferences("patrol_test",MODE_PRIVATE).edit().putString("events",new JSONArray(patrolLogs).toString()).apply();
        }catch(Exception ignored){}}
    void logsScreen(){
        heading(body,"Diagnostics");note(body,"Diagnostic events omit actual UIDs, NDEF payload contents and location coordinates. Patrol test logs are separate.");
        panelText(body,"Android API "+Build.VERSION.SDK_INT+"\nNFC adapter: "+(adapter!=null)+"\nEnabled: "+(adapter!=null&&adapter.isEnabled())+"\nHCE: "+supportsHce()+"\nBackups: "+backups.size());
        button(body,"Export diagnostics JSON",()->exportFile(new JSONArray(diagnostics).toString(),"zak-nfc-diagnostics.json"),true);
        for(JSONObject j:diagnostics)panelText(body,j.optString("time")+" • "+j.optString("event")+"\n"+j.optString("detail"));
        button(body,"Clear diagnostics",()->{diagnostics.clear();getSharedPreferences("diagnostics",MODE_PRIVATE).edit().remove("events").apply();render();},false);
    }
    void arm(Request r){
        if(!resumed||busy){if(r.managerAction!=null)r.managerAction.clearSecrets();setStatus("Wait for the current operation.");return;}
        if(adapter==null||!adapter.isEnabled()){if(r.managerAction!=null)r.managerAction.clearSecrets();setStatus("Enable NFC and retry.");return;}
        stopEmulation(false);cancelScan(false);
        if(!r.kind.equals("write")&&!r.kind.equals("manage-action")&&locationEnabled&&!locationGranted()&&!locationWasAsked()){
            setStatus("Grant location access if desired, then tap Scan again.");requestScanLocation();return;
        }
        startLocation(r);
        pending.set(r);
        String msg=r.kind.equals("manage-action")?"Tap the same personal tag you just scanned.":r.kind.equals("write")?"Hold a blank replacement tag. Keep the original away.":r.kind.startsWith("compare")?"Hold Tag "+sides[Integer.parseInt(r.kind.substring(7))]+".":"Hold the tag against the back of your phone.";
        setStatus(msg+(r.captureLocation?(locationListener!=null?" Seeking location.":" "+locationReason+"."):""));
        try {adapter.enableReaderMode(this,this,NfcAdapter.FLAG_READER_NFC_A|NfcAdapter.FLAG_READER_NFC_B|NfcAdapter.FLAG_READER_NFC_F|NfcAdapter.FLAG_READER_NFC_V|NfcAdapter.FLAG_READER_NFC_BARCODE,null);
            handler.postDelayed(()->{if(pending.compareAndSet(r,null)){if(r.managerAction!=null)r.managerAction.clearSecrets();disableReader();stopLocation();setStatus("Scan timed out after 30 seconds.");diag("TIMEOUT",r.kind);}},30000);
        } catch(Exception ex){if(pending.compareAndSet(r,null)&&r.managerAction!=null)r.managerAction.clearSecrets();stopLocation();setStatus("Could not activate reader: "+ex.getMessage());}
    }
    void disableReader(){if(adapter!=null)try{adapter.disableReaderMode(this);}catch(Exception ignored){}}
    void cancelScan(boolean announce){
        Request p=pending.getAndSet(null);if(p!=null&&p.managerAction!=null)p.managerAction.clearSecrets();
        if(locationWait!=null){finishLocationWait();return;}
        if(!busy){disableReader();stopLocation();}
        if(announce)setStatus(busy?"Operation already in progress; hold tag until it finishes.":p==null?"No active scan.":"Scan cancelled.");
    }
    @Override public void onTagDiscovered(Tag tag){
        Request request=pending.getAndSet(null);if(request==null)return;
        busy=true;
        final long scanElapsedMs=SystemClock.elapsedRealtime();
        final String scanTime=Instant.now().toString();
        TagSnapshot captured=null;String result=null,error=null;
        try{
            if(request.managerAction!=null){try{result=performManager(tag,request.managerAction);}finally{request.managerAction.clearSecrets();}}
            else if(request.kind.equals("write")){boolean verified=writeTag(tag,request.source,request.allowFormat);result=verified?"Write complete. Read-back matched source NDEF bytes. Scan again to compare hardware IDs.":"Format/write completed; not yet verified. Re-scan the replacement and compare.";}
            else {captured=readTag(tag);if(!request.kind.equals("patrol")){captured.liveChip=NtagInspector.inspect(tag);captured.chipInfo=captured.liveChip.json();}captured.captured=scanTime;result="Read complete. Hardware ID: "+TagSnapshot.visible(captured.uid);}
        }catch(Exception e){error=e.getClass().getSimpleName()+": "+(e.getMessage()==null?"NFC operation failed":e.getMessage());}
        final TagSnapshot c=captured;final String success=result,fail=error;
        runOnUiThread(()->{
            disableReader();
            if(c!=null&&request.captureLocation){
                final Runnable finish=()->{
                    locationWait=null;
                    ScanFix fix=ScanFix.choose(locationFixes,scanElapsedMs);
                    c.attachLocation(fix,scanElapsedMs,locationReason);
                    stopLocation();completeScan(request,c,success,fail);
                };
                long remaining=ScanFix.MAX_AFTER_MS-(SystemClock.elapsedRealtime()-scanElapsedMs);
                if(ScanFix.choose(locationFixes,scanElapsedMs)==null&&locationListener!=null&&resumed&&remaining>0){
                    waitingScanElapsedMs=scanElapsedMs;
                    setStatus("NFC read complete. Waiting briefly for a location fix…");
                    locationWait=finish;handler.postDelayed(finish,remaining);
                }else finish.run();
            }else{
                if(c!=null)c.locationStatus="Location tagging disabled";
                stopLocation();completeScan(request,c,success,fail);
            }
        });
    }
    void completeScan(Request request,TagSnapshot c,String success,String fail){
            busy=false;
            if(fail!=null){if(request.managerAction!=null){loadManager(null);render();}setStatus("Failed: "+fail);diag("NFC_ERROR",request.kind+"; "+fail.split(":")[0]);return;}
            setStatus(success);
            if(c!=null){
                if(request.kind.startsWith("compare")){int idx=Integer.parseInt(request.kind.substring(7));compare[idx]=c;comparisonDiagnostic();}
                else {last=c;if(request.kind.equals("manager")){loadManager(c);managerDiagnostic(c);}if(request.kind.equals("patrol")){patrolEvent("CHECKPOINT_SCAN",c);setStatus("Demo checkpoint logged. "+success);}}
                diag("NFC_READ","records="+c.records().length+"; UID available="+!c.uid.isEmpty()+"; location="+(c.scanLocation!=null?"captured":c.locationStatus));
                setStatus(status+" • "+(c.scanLocation!=null?"Location captured":c.locationStatus));
            } else if(request.managerAction!=null){loadManager(null);diag("TAG_MANAGER",request.managerAction.operation+" completed; re-scan needed");} else {diag("NFC_WRITE",success.startsWith("Write complete")?"NDEF verified":"Format/write; re-scan required");compare[0]=request.source;}
            render();
    }
    TagSnapshot readTag(Tag tag) throws Exception {
        String uid=tag.getId()==null?"":TagSnapshot.hex(tag.getId());String[] tech=tag.getTechList();
        Ndef n=Ndef.get(tag);byte[] data=null;String type=NdefFormatable.get(tag)!=null?"NDEF-formattable":"Non-NDEF / unavailable";int cap=-1;Boolean writable=null;
        if(n!=null){try{type=n.getType();cap=n.getMaxSize();writable=n.isWritable();n.connect();NdefMessage m=n.getNdefMessage();if(m!=null)data=m.toByteArray();}catch(Exception ex){type="NDEF read failed ("+ex.getClass().getSimpleName()+"); UID only";}finally{try{n.close();}catch(Exception ignored){}}}
        return new TagSnapshot("NFC tag "+TagSnapshot.visible(uid),uid,Instant.now().toString(),type,tech,cap,writable,data,"Native scan");
    }
    boolean writeTag(Tag tag,TagSnapshot source,boolean allowFormat) throws Exception {
        String uid=TagSnapshot.norm(TagSnapshot.hex(tag.getId()));
        if(!TagSnapshot.norm(source.uid).isEmpty()&&uid.equals(TagSnapshot.norm(source.uid)))throw new Exception("Original hardware UID detected. Remove the original and use a replacement.");
        NdefMessage message=new NdefMessage(source.ndef);Ndef n=Ndef.get(tag);
        if(n!=null){
            n.connect();try{
                NdefMessage existing=n.getNdefMessage();
                if(existing!=null)for(NdefRecord r:existing.getRecords())if(r.getTnf()!=NdefRecord.TNF_EMPTY)throw new Exception("Destination already contains NDEF records. Use a blank tag.");
                if(!n.isWritable())throw new Exception("Destination is read-only.");
                if(source.ndef.length>n.getMaxSize())throw new Exception("Destination capacity is too small.");
                n.writeNdefMessage(message);NdefMessage reread=n.getNdefMessage();
                if(reread==null||!Arrays.equals(reread.toByteArray(),source.ndef))throw new Exception("Write was attempted but read-back differs. Inspect destination before retrying.");
            }finally{n.close();}return true;
        }
        NdefFormatable f=NdefFormatable.get(tag);
        if(!allowFormat||f==null)throw new Exception("Tag is not a compatible formatted, writable NDEF tag.");
        f.connect();try{f.format(message);}finally{f.close();}
        // Android may not expose a new Ndef technology handle until rediscovery.
        return false;
    }
    void diag(String event,String detail){
        try{JSONObject j=new JSONObject().put("time",Instant.now().toString()).put("event",event).put("detail",detail);diagnostics.add(0,j);if(diagnostics.size()>150)diagnostics.remove(diagnostics.size()-1);getSharedPreferences("diagnostics",MODE_PRIVATE).edit().putString("events",new JSONArray(diagnostics).toString()).apply();}catch(Exception ignored){}
    }
    AtomicFile backupFile(){return new AtomicFile(new File(getFilesDir(),"nfc_backups.json"));}
    void loadStore(){
        try{
            AtomicFile f=backupFile();
            if(f.getBaseFile().exists()){
                JSONArray list=new JSONArray(new String(f.readFully(),StandardCharsets.UTF_8));for(int i=0;i<list.length();i++)backups.add(TagSnapshot.fromJson(list.getJSONObject(i)));if(!backups.isEmpty())selected=backups.get(0);
            }
        }catch(Exception e){storageError="Backup storage could not be read. Existing file retained; export/recover before modifying.";backups.clear();}
        try{JSONArray d=new JSONArray(getSharedPreferences("diagnostics",MODE_PRIVATE).getString("events","[]"));for(int i=0;i<d.length();i++)diagnostics.add(d.getJSONObject(i));}catch(Exception ignored){}
        try{JSONArray p=new JSONArray(getSharedPreferences("patrol_test",MODE_PRIVATE).getString("events","[]"));for(int i=0;i<p.length();i++)patrolLogs.add(p.getJSONObject(i));}catch(Exception ignored){}
    }
    boolean persistBackups(){
        if(!storageError.isEmpty()){setStatus(storageError);return false;}
        AtomicFile f=backupFile();FileOutputStream out=null;
        try{JSONArray arr=new JSONArray();for(TagSnapshot b:backups)arr.put(b.toJson());out=f.startWrite();out.write(arr.toString().getBytes(StandardCharsets.UTF_8));f.finishWrite(out);return true;}
        catch(Exception e){if(out!=null)f.failWrite(out);setStatus("Could not save backup; previous storage retained.");return false;}
    }
    void importFile(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/json");startActivityForResult(i,PICK_IMPORT);
    }
    void exportFile(String data,String name){
        exportData=data;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/json");i.putExtra(Intent.EXTRA_TITLE,name);startActivityForResult(i,SAVE_EXPORT);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null){exportData=null;return;}
        try{
            if(request==PICK_IMPORT){
                try(InputStream in=getContentResolver().openInputStream(data.getData());ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    if(in==null)throw new IOException("No file data");byte[] buf=new byte[8192];int len;while((len=in.read(buf))!=-1){if(out.size()+len>1024*1024)throw new IOException("Backup exceeds 1 MB");out.write(buf,0,len);}
                    TagSnapshot t=TagSnapshot.fromJson(new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8)));saveSnapshot(t,t.name);
                }
            }else if(request==SAVE_EXPORT&&exportData!=null){
                try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new IOException("No output stream");out.write(exportData.getBytes(StandardCharsets.UTF_8));}setStatus("Export saved.");
            }
        }catch(Exception e){setStatus("File operation failed: "+e.getMessage());}
        finally{exportData=null;}
    }
}
