package com.igareck.antidpi;
import android.content.*;import android.net.Uri;import android.os.*;import android.provider.Settings;import java.util.*;import java.util.concurrent.*;import java.util.function.*;import org.json.*;
/** Actual bootstrap, provider, permission policy and connected Wi-Fi policy; Android APIs are fixtures. */
public final class UsbActivationHarness {
 static int checks;
 interface Checked {void run()throws Exception;}
 static void check(boolean ok,String name){checks++;if(!ok)throw new AssertionError(name);}
 static void reject(Checked body,String name)throws Exception{boolean rejected=false;try{body.run();}catch(Exception expected){rejected=true;}check(rejected,name);}
 static void await(BooleanSupplier c)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!c.getAsBoolean()){if(System.nanoTime()>end)throw new AssertionError("Fixture deadline");Thread.sleep(5);}}
 static CompletableFuture<String> usb(){return CompletableFuture.supplyAsync(()->{try{return EmbeddedAdb.launchUsbWorker();}catch(Exception e){throw new CompletionException(e);}});}
 static JSONObject request(String script)throws Exception{return new JSONObject(script.substring(script.indexOf('{'),script.indexOf('}')+1));}
 static String descriptor()throws Exception{return new JSONObject().put("protocol",WorkerChannel.PROTOCOL).put("port",12345).put("pid",1234).put("epoch",UUID.randomUUID().toString()).put("application_id",AppIdentity.PACKAGE_NAME).toString();}
 static Bundle snapshot(JSONObject request,long current,boolean adbProfile,boolean adbOnly,boolean defaultAdb) {
  Bundle args=new Bundle();
  args.putString("nonce",request.optString("bootstrap_nonce"));
  args.putString("capability",request.optString("capability"));
  args.putLong("current",current);
  args.putBoolean("readable",true);
  args.putBoolean("can_restore_current",true);
  args.putBoolean("debug_enabled",true);
  args.putBoolean("accepts_adb_profile",adbProfile);
  args.putBoolean("adb_only",adbOnly);
  args.putBoolean("default_is_adb",defaultAdb);
  return args;
 }

 public static final class UsbSystem {
  static final long SEC_CHARGING=262144;
  final Context app;
  long current=4;
  long active=4;
  int writes,activeWrites;
  UsbSystem(Context app){this.app=app;}
  public long getScreenUnlockedFunctions(){return current;}
  public long getCurrentFunctions(){return active;}
  public static boolean areSettableFunctions(long mode){
   return mode==0||mode==4||"samsung".equals(Build.MANUFACTURER)&&mode==SEC_CHARGING;
  }
  public static long usbFunctionsFromString(String value){return "sec_charging".equals(value)?SEC_CHARGING:0;}
  public static String usbFunctionsToString(long value){return value==SEC_CHARGING?"sec_charging":"";}
  public void setScreenUnlockedFunctions(long mode){
   check(UsbModeChange.hasBackup(app),"System write ran before the Android default was saved");
   current=mode;
   writes++;
   if("samsung".equals(Build.MANUFACTURER))applyActive(mode);
  }
  public void setCurrentFunctions(long mode){
   activeWrites++;
   applyActive(mode);
  }
  private void applyActive(long mode){
   active=mode;
   String functions=mode==SEC_CHARGING?"sec_charging,adb":mode==4?"mtp,adb":"adb";
   SystemProperties.config=functions;
   SystemProperties.state=functions;
  }
 }

 static void launchWithSystemMode(Context detached,UsbModeChange.ShellCommand commands,
         UsbActivationProvider provider,Uri uri)throws Exception{
  CompletableFuture<String> ready=CompletableFuture.supplyAsync(()->{
   try{return EmbeddedAdb.launchUsbWorker(true);}catch(Exception e){throw new CompletionException(e);}
  });
  await(EmbeddedAdb::busy);
  JSONObject input=request(new String(provider.openFile(uri,"r").readAll(),java.nio.charset.StandardCharsets.UTF_8));
  UsbModeChange.runShell(detached,input,commands);
  String desc=descriptor(),nonce=input.getString("bootstrap_nonce"),cap=input.getString("capability");
  EmbeddedAdb.bootstrapReply(nonce,desc,AdbBootstrap.proof(cap,nonce,desc));
  ready.get(2,TimeUnit.SECONDS);
 }

 static void shellUsbModeChecks(Context app,UsbActivationProvider provider,Uri uri)throws Exception{
  UsbSystem system=new UsbSystem(app);
  Context detached=new Context(){
   @Override public Object getSystemService(String name){return USB_SERVICE.equals(name)?system:super.getSystemService(name);}
   @Override public ContentResolver getContentResolver(){throw new SecurityException("No registered application thread");}
   @Override public Context createPackageContext(String name,int flags){throw new SecurityException("No registered application thread");}
  };
  List<String> phases=new ArrayList<>();
  UsbModeChange.ShellCommand commands=args->{
   if(Arrays.equals(args,new String[]{"/system/bin/cmd","settings","get","global","adb_enabled"}))return "1\n";
   check(Arrays.asList(args).subList(0,8).equals(Arrays.asList("/system/bin/content","call","--user","0",
       "--uri","content://"+AppIdentity.PACKAGE_NAME+".usb","--method",UsbModeChange.PROVIDER_METHOD)),
       "USB settings were not called through shell for the application user");
   check("--arg".equals(args[8]),"USB settings did not specify a fixed action");
   String action=args[9];
   phases.add(action);
   Bundle extras=new Bundle();
   for(int i=10;i<args.length;i+=2){
    check("--extra".equals(args[i]),"USB mode status was not passed as a Bundle extra");
    String[] kv=args[i+1].split(":",3);
    switch(kv[1]){
     case "b":extras.putBoolean(kv[0],Boolean.parseBoolean(kv[2]));break;
     case "l":extras.putLong(kv[0],Long.parseLong(kv[2]));break;
     case "s":extras.putString(kv[0],kv[2]);break;
     default:throw new AssertionError("Unsupported fixture argument");
    }
   }
   Bundle reply=provider.call(UsbModeChange.PROVIDER_METHOD,action,extras);
   if(reply.containsKey("target"))return "Result: Bundle[{target="+reply.getLong("target")
       +", usb_mode_plan="+reply.getString("usb_mode_plan")+", write="+reply.getBoolean("write")+"}]\n";
   return "Result: Bundle[{}]\n";
  };
  UsbModeChange.enable(app,true);
  CompletableFuture<String> ready=CompletableFuture.supplyAsync(()->{
   try{return EmbeddedAdb.launchUsbWorker(true);}catch(Exception e){throw new CompletionException(e);}
  });
  await(EmbeddedAdb::busy);
  JSONObject input=request(new String(provider.openFile(uri,"r").readAll(),java.nio.charset.StandardCharsets.UTF_8));
  UsbModeChange.runShell(detached,input,commands);
  check(phases.equals(Arrays.asList("plan","verify"))&&system.writes==1&&system.current==0
      &&UsbModeChange.APPLIED.equals(UsbModeChange.result(app)), "Shell write did not replace and verify File Transfer");
  String desc=descriptor(), nonce=input.getString("bootstrap_nonce"), cap=input.getString("capability");
  EmbeddedAdb.bootstrapReply(nonce,desc,AdbBootstrap.proof(cap,nonce,desc));
  ready.get(2,TimeUnit.SECONDS);
  CompletableFuture<Void> restored=CompletableFuture.runAsync(()->{
   try{EmbeddedAdb.restoreUsbMode(true,()->true);}catch(Exception e){throw new CompletionException(e);}
  });
  await(EmbeddedAdb::busy);
  input=request(new String(provider.openFile(uri,"r").readAll(),java.nio.charset.StandardCharsets.UTF_8));
  UsbModeChange.runShell(detached,input,commands);
  restored.get(2,TimeUnit.SECONDS);
  check(phases.equals(Arrays.asList("plan","verify","plan","verify"))&&system.writes==2&&system.current==4
      &&UsbModeChange.RESTORED.equals(UsbModeChange.result(app))&&!UsbModeChange.hasBackup(app),
      "Shell restore did not return the saved system default");
  UsbModeChange.enable(app,true);
  UsbModeChange already=UsbModeChange.activation(app,true);
  Bundle unchanged=snapshot(input,0,false,true,true);
  check(!already.plan(app,unchanged).getBoolean("write")&&!UsbModeChange.hasBackup(app),
      "A USB mode already set in Android should not write a setting or create a backup");
  already.verify(app,unchanged);
  check(UsbModeChange.ALREADY_SELECTED.equals(UsbModeChange.result(app)),
      "No-change activation lost its separate status");
  UsbModeChange.enable(app,false);

  Build.MANUFACTURER="samsung";
  SystemProperties.defaultConfig="sec_charging,adb";
  system.applyActive(4);
  UsbModeChange.enable(app,true);
  launchWithSystemMode(detached,commands,provider,uri);
  check(system.current==UsbSystem.SEC_CHARGING&&system.active==UsbSystem.SEC_CHARGING
      &&UsbModeChange.APPLIED.equals(UsbModeChange.result(app)), "Samsung charging did not select sec_charging");
  check(UsbModeChange.hasBackup(app)&&system.writes==3&&system.activeWrites==0,
      "Samsung charging did not save File Transfer before the default write");
  launchWithSystemMode(detached,commands,provider,uri);
  check(system.writes==3&&system.activeWrites==0&&UsbModeChange.ALREADY_SELECTED.equals(UsbModeChange.result(app)),
      "A matching Samsung profile reapplied USB functions");
  system.applyActive(4);
  launchWithSystemMode(detached,commands,provider,uri);
  check(system.writes==3&&system.activeWrites==1&&system.active==UsbSystem.SEC_CHARGING,
      "Samsung configuration still exposed MTP when the saved mode was already charging");
  UsbModeChange mismatched=UsbModeChange.activation(app,true);
  Bundle samsungState=snapshot(input,UsbSystem.SEC_CHARGING,false,false,false);
  samsungState.putBoolean("samsung",true);
  samsungState.putLong("charging_profile",UsbSystem.SEC_CHARGING);
  samsungState.putBoolean("samsung_charging_active",false);
  mismatched.plan(app,samsungState);
  mismatched.verify(app,samsungState);
  check(UsbModeChange.UNVERIFIED.equals(UsbModeChange.result(app)),
      "The saved Samsung charging value alone was reported as success");
  system.current=0;
  system.applyActive(0);
  SystemProperties.samsungDefault="adb";
  launchWithSystemMode(detached,commands,provider,uri);
  check(system.writes==3&&system.activeWrites==1&&UsbModeChange.SAMSUNG_ADB_ONLY.equals(UsbModeChange.result(app)),
      "A healthy Samsung ADB-only profile was unnecessarily overwritten");

  SystemProperties.samsungDefault="";
  UsbModeChange.requestReturn(app);
  long original=UsbModeChange.savedProfile(app);
  check(UsbModeChange.returnPending(app)&&original==4,
      "A later activation replaced the original Samsung profile");
  long observed=UsbModeChange.restoreDefault(detached,original);
  check(system.current==4&&system.active==4&&system.writes==4&&UsbModeChange.hasBackup(app),
      "The live worker did not return the saved default");
  check(UsbModeChange.completeReturn(app,observed)&&!UsbModeChange.hasBackup(app)&&UsbModeChange.enabled(app),
      "Successful return did not clear the backup or preserve the checkbox");
  Build.MANUFACTURER="fixture";
  SystemProperties.defaultConfig="adb";
  SystemProperties.config="";
  SystemProperties.state="";
 }

 static void usbModeChecks(Context context,UsbActivationProvider provider,Uri uri)throws Exception{
  check(UsbModeChange.enabled(context)&&UsbModeChange.activation(context,true)!=null,
      "A fresh installation did not enable the stable USB profile");
  check(UsbModeChange.activation(context,false)==null,"Cleanup-only bootstrap requested a USB write");
  UsbModeChange.enable(context,false);
  check(UsbModeChange.activation(context,true)==null,"Disabled option requested a USB write");
  UsbModeChange.enable(context,true);

  CompletableFuture<String> ready=CompletableFuture.supplyAsync(()->{
   try{return EmbeddedAdb.launchUsbWorker(true);}catch(Exception e){throw new CompletionException(e);}
  });
  await(EmbeddedAdb::busy);
  check(provider.call("usb_mode_retry",null,null).getBoolean("retry_usb_mode"),"USB script could not discover opt-in reconnect");
  JSONObject original=request(new String(provider.openFile(uri,"r").readAll(),java.nio.charset.StandardCharsets.UTF_8));
  check(original.optBoolean("configure_usb")&&!original.optBoolean("restore_usb_only"),"Manual USB start omitted the selected mode");
  Bundle status=snapshot(original,4,false,false,false);
  Bundle forged=snapshot(new JSONObject(),4,false,false,false);
  reject(()->provider.call(UsbModeChange.PROVIDER_METHOD,"plan",forged),"USB settings accepted a forged capability");
  Binder.uid=10374;
  reject(()->provider.call(UsbModeChange.PROVIDER_METHOD,"plan",status),"USB settings accepted a regular app caller");
  Binder.uid=2000;
  reject(()->provider.openFile(uri,"r"),"Retry issued before a USB mode write");
  Bundle plan=provider.call(UsbModeChange.PROVIDER_METHOD,"plan",status);
  check(plan.getBoolean("write")&&plan.getLong("target")==0&&UsbModeChange.hasBackup(context),"Charging only write started without preserving the original MTP profile");
  JSONObject reconnected=request(new String(provider.openFile(uri,"r").readAll(),java.nio.charset.StandardCharsets.UTF_8));
  check(!original.getString("bootstrap_nonce").equals(reconnected.getString("bootstrap_nonce")),"USB reconnect did not replace the original nonce");
  reject(()->provider.call(UsbModeChange.PROVIDER_METHOD,"verify",status),"Obsolete USB attempt recorded a result after reconnect");
  reject(()->provider.openFile(uri,"r"),"USB settings issued more than one reconnect");
  Bundle updated=snapshot(reconnected,0,false,false,false);
  plan=provider.call(UsbModeChange.PROVIDER_METHOD,"plan",updated);
  check(plan.getLong("target")==0&&!plan.getBoolean("write"),"USB reconnect wrote the profile twice");
  provider.call(UsbModeChange.PROVIDER_METHOD,"verify",updated);
  String d=descriptor();
  String nonce=reconnected.getString("bootstrap_nonce"),token=reconnected.getString("capability");
  EmbeddedAdb.bootstrapReply(nonce,d,AdbBootstrap.proof(token,nonce,d));
  ready.get(2,TimeUnit.SECONDS);
  check(!provider.call("usb_mode_retry",null,null).getBoolean("retry_usb_mode"),"Completed activation kept the USB reconnect flag");
  check(UsbModeChange.APPLIED.equals(UsbModeChange.result(context)),"Reconnected USB activation did not verify the saved profile");
  check(UsbCommands.WINDOWS.start(true).contains("Start-Sleep")&&UsbCommands.UNIX.start(true).contains("sleep 2"),"Opt-in USB commands omitted reconnect");

  UsbModeChange restart=UsbModeChange.activation(context,true);
  Bundle now=snapshot(original,0,false,true,true);
  check(!restart.plan(context,now).getBoolean("write")&&UsbModeChange.savedProfile(context)==4,
      "Restarting the module rewrote the stable profile or replaced its backup");
  restart.verify(context,now);

  UsbModeChange.enable(context,false);
  check(UsbModeChange.hasBackup(context)&&UsbModeChange.activation(context,true)==null,
      "Unchecking changed the old mode or left future writes enabled");
  UsbModeChange.requestReturn(context);
  check(!UsbModeChange.completeReturn(context,0)&&UsbModeChange.returnPending(context),
      "Unconfirmed USB return cleared the original profile");
  CompletableFuture<Void> restored=CompletableFuture.runAsync(()->{
   try{EmbeddedAdb.restoreUsbMode(true,()->true);}catch(Exception e){throw new CompletionException(e);}
  });
  await(EmbeddedAdb::busy);
  JSONObject restore=request(new String(provider.openFile(uri,"r").readAll(),java.nio.charset.StandardCharsets.UTF_8));
  check(restore.optBoolean("restore_usb_only"),"Restore requested a new packet worker");
  plan=provider.call(UsbModeChange.PROVIDER_METHOD,"plan",snapshot(restore,0,false,true,true));
  check(plan.getBoolean("write")&&plan.getLong("target")==4,"Changing modes replaced the original MTP backup");
  provider.call(UsbModeChange.PROVIDER_METHOD,"verify",snapshot(restore,4,false,false,false));
  restored.get(2,TimeUnit.SECONDS);
  check(!UsbModeChange.hasBackup(context)&&!UsbModeChange.enabled(context)
      &&UsbModeChange.RESTORED.equals(UsbModeChange.result(context)), "Verified restoration changed the saved checkbox or retained the backup");
 }

 public static void main(String[] args)throws Exception{
  Context context=new Context();EmbeddedAdb.init(context);
  Settings.Global.value=0;Settings.Global.writes=0;context.permission=false;
  check(!AutoActivation.requestDebugging(context)&&Settings.Global.writes==0,"Unprivileged app wrote protected settings");
  context.permission=true;check(AutoActivation.requestDebugging(context)&&Settings.Global.value==1&&Settings.Global.writes==1,"Granted activation did not enable only Wi-Fi debugging");
  check("adb_wifi_enabled".equals(Settings.Global.lastKey),"Activation changed another global setting");
  AutoActivation.requestDebugging(context);check(Settings.Global.writes==1,"Already enabled debugging was rewritten");
  Settings.Global.denied=true;check(!AutoActivation.requestDebugging(context),"Provider denial was reported as success");Settings.Global.denied=false;
  Settings.Global.value=0;context.cm.wifi=true;AutoActivation.configure(context,false);check(!EmbeddedAdb.backgroundLaunchAllowed(),"Disabled auto option admitted a background activation");
  AutoActivation.configure(context,true);check(EmbeddedAdb.backgroundLaunchAllowed(),"Trusted Wi-Fi plus granted auto permission could not recover");
  context.cm.wifi=false;check(!EmbeddedAdb.backgroundLaunchAllowed(),"Only SIM caused an unrequested background hotspot experiment");
  context.permission=false;context.cm.wifi=true;check(!EmbeddedAdb.backgroundLaunchAllowed(),"Missing settings permission admitted auto-enable");context.permission=true;context.cm.wifi=false;
  Settings.Global.value=1;
  check(!EmbeddedAdb.backgroundLaunchAllowed(),"A stale enabled setting without Wi-Fi admitted background launch");
  UsbActivationProvider provider=new UsbActivationProvider();
  String address="content://"+AppIdentity.PACKAGE_NAME+".usb/start";Uri uri=Uri.parse(address);
  reject(()->provider.openFile(uri,"r"),"USB script available without explicit pending operation");
  check(!EmbeddedAdb.paired(),"Fixture unexpectedly paired before first USB activation");CompletableFuture<String> ready=usb();await(EmbeddedAdb::busy);
  Binder.uid=10374;reject(()->provider.openFile(uri,"r"),"App UID read privileged USB script");Binder.uid=0;reject(()->provider.openFile(uri,"r"),"Root substituted for required shell UID");Binder.uid=2000;
  reject(()->provider.openFile(Uri.parse("content://x/other"),"r"),"USB provider accepted a different operation");reject(()->provider.openFile(uri,"w"),"USB provider allowed mutation");
  String script=new String(provider.openFile(uri,"r").readAll(),java.nio.charset.StandardCharsets.UTF_8);JSONObject input=request(script);String cap=input.getString("capability"),nonce=input.getString("bootstrap_nonce");
  check(input.getInt("app_uid")==10374&&input.getInt("protocol")==18,"USB bootstrap targeted another UID/protocol");
  check(script.contains("/data/app/igareck/base.apk")&&script.contains("setsid -w /system/bin/true")
      &&script.contains(" | /system/bin/toybox setsid \"$@\" "), "USB script must support older setsid and pipe the bootstrap request");
  String shell="content read --uri "+address+" | sh";
  check(UsbCommands.WINDOWS.devices().equals(".\\adb.exe devices -l")
      &&UsbCommands.WINDOWS.start().equals(".\\adb.exe -d shell \""+shell+"\""),"Incorrect PowerShell USB commands");
  check(UsbCommands.UNIX.devices().equals("./adb devices -l")
      &&UsbCommands.UNIX.start().equals("./adb -d shell '"+shell+"'"),"Incorrect Linux/macOS USB commands");
  check(!shell.contains(cap)&&!shell.contains(nonce),"Clipboard command exposed the USB request");
  reject(()->provider.openFile(uri,"r"),"One-time USB script was issued twice");
  String description=descriptor();EmbeddedAdb.bootstrapReply(nonce,description,"0".repeat(64));Thread.sleep(25);check(!ready.isDone(),"Forged USB receipt finished activation");
  EmbeddedAdb.bootstrapReply(UUID.randomUUID().toString(),description,AdbBootstrap.proof(cap,nonce,description));Thread.sleep(25);check(!ready.isDone(),"Stale nonce finished USB activation");
  EmbeddedAdb.bootstrapReply(nonce,description,AdbBootstrap.proof(cap,nonce,description));JSONObject returned=new JSONObject(ready.get(2,TimeUnit.SECONDS));check(cap.equals(returned.getString("capability")),"Authenticated USB bootstrap failed without prior Wi-Fi pairing");check(!EmbeddedAdb.busy(),"Completed USB wait left operation busy");
  reject(()->provider.openFile(uri,"r"),"Completed USB request remained readable");check(AppLog.lines.stream().noneMatch(line->line.contains(cap)),"USB capability leaked into logs");
  CompletableFuture<String> cancel=usb();await(EmbeddedAdb::busy);EmbeddedAdb.cancel();reject(()->cancel.get(2,TimeUnit.SECONDS),"USB wait ignored Cancel");check(!EmbeddedAdb.busy(),"Cancelled USB wait stayed busy");
  CompletableFuture<String> expired=usb();await(EmbeddedAdb::busy);SystemClock.offset+=181000;reject(()->expired.get(2,TimeUnit.SECONDS),"USB wait was not time bounded");SystemClock.offset=0;
  check(!EmbeddedAdb.busy(),"Timed-out USB activation stayed busy");
  usbModeChecks(context,provider,uri);
  shellUsbModeChecks(context,provider,uri);
  EmbeddedAdb.pair(12345,"123456");context.cm.wifi=false;Settings.Global.value=1;
  try{
   EmbeddedAdb.launchWorker();throw new AssertionError("Paired activation without Wi-Fi was accepted");
  }catch(EmbeddedAdb.ActivationRequiredException e){
   check(e.getMessage().contains("Сопряжение сохранено")&&e.getMessage().contains("Wi-Fi")&&e.getMessage().contains("Запуск через USB"),"Activation requirement lost its guidance");
  }
  check(EmbeddedAdb.paired()&&!EmbeddedAdb.busy(),"Precondition changed pairing or left a pending activation");
  context.cm.wifi=true;
  int discoveries=context.nsd.scoped+context.nsd.legacy;
  reject(()->EmbeddedAdb.launchWorker(false,()->false),"Cancelled recovery started bootstrap");
  check(context.nsd.scoped+context.nsd.legacy==discoveries&&!EmbeddedAdb.busy(),"Cancelled recovery touched discovery or stayed busy");
  java.util.concurrent.atomic.AtomicBoolean keep=new java.util.concurrent.atomic.AtomicBoolean(true);
  CompletableFuture<String> automatic=CompletableFuture.supplyAsync(()->{try{return EmbeddedAdb.launchWorker(false,keep::get);}catch(Exception e){throw new CompletionException(e);}});
  await(EmbeddedAdb::busy);keep.set(false);reject(()->automatic.get(2,TimeUnit.SECONDS),"Automatic discovery ignored its own cancellation");
  check(!EmbeddedAdb.busy()&&!EmbeddedAdb.searching(),"Cancelled automatic discovery leaked NSD/busy state");
  UsbModeChange.enable(context,true);
  PacketBridge.active=true;
  UsbModeChange.enable(context,false);
  check(UsbModeChange.restartRequired(context),"Live module from an older build missed its first USB option change");
  UsbModeChange.enable(context,true);
  check(!UsbModeChange.restartRequired(context),"Undoing the USB option change left a restart warning");
  AutoActivation.setRestoreEnabled(context,false);
  AutoActivation.configure(context,false);
  check(!UsbModeChange.restartRequired(context),"Change to the automatic recovery options asked for restart");
  UsbModeChange.enable(context,false);
  UsbModeChange.recordActivation(context,false);
  check(!UsbModeChange.restartRequired(context),"Confirmed restart did not acknowledge the USB option");
  UsbModeChange.enable(context,true);
  check(UsbModeChange.restartRequired(context),"Changing the option after a restart did not show the warning");
  PacketBridge.active=false;
  check(!UsbModeChange.restartRequired(context),"Inactive network module asked for restart");
  System.out.println(new JSONObject().put("passed",true).put("checks",checks).put("production_bootstrap",true)
      .put("production_usb_provider",true).put("android_apis","explicit fixtures").put("physical_usb_or_samsung_tested",false)
      .put("windows_devices",UsbCommands.WINDOWS.devices()).put("windows_start",UsbCommands.WINDOWS.start())
      .put("unix_devices",UsbCommands.UNIX.devices()).put("unix_start",UsbCommands.UNIX.start()));
 }
}
