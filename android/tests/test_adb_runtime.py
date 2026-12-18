#!/usr/bin/env python3
"""Production ADB recovery against simulated stale adbd, system hints and Wi-Fi authorization."""
import argparse,json,pathlib,subprocess
p=argparse.ArgumentParser();p.add_argument('--jdk',required=True);p.add_argument('--json-jar',required=True);a=p.parse_args()
r=pathlib.Path(__file__).resolve().parents[1];out=r/'build/adb-runtime';out.mkdir(parents=True,exist_ok=True)
base=r/'tests/activation_service/java';over=r/'tests/usb_activation/java'
files={str(f.relative_to(base)):f for f in (base/'android').rglob('*.java')}
files.update({str(f.relative_to(over)):f for f in over.rglob('*.java') if f.name!='UsbActivationHarness.java'})
fixtures={
'android/os/SystemClock.java':'''package android.os;public class SystemClock {public static volatile long offset;public static long elapsedRealtime(){return System.nanoTime()/1000000*20+offset;}}''',
'android/os/SystemProperties.java':'''package android.os;public class SystemProperties {public static volatile String port="";public static String get(String k,String d){return port;}}''',
'android/provider/Settings.java':'''package android.provider;import java.util.*;public class Settings {public static class Global {public static volatile int value=-1,writes;public static boolean denied,revive;public static String lastKey;public static final List<Integer> history=new java.util.concurrent.CopyOnWriteArrayList<>();public static int getInt(android.content.ContentResolver r,String k,int d){lastKey=k;if(denied)throw new SecurityException();return value;}public static boolean putInt(android.content.ContentResolver r,String k,int v){if(denied)throw new SecurityException();if(!k.equals("adb_wifi_enabled"))throw new AssertionError("Unrelated setting changed");lastKey=k;writes++;history.add(v);value=v;if(v==0)android.os.SystemProperties.port="";if(v==1&&revive)android.os.SystemProperties.port="22222";return true;}}}''',
'com/igareck/antidpi/AdbClient.java':'''package com.igareck.antidpi;
import android.content.Context;
import io.github.muntashirakon.adb.AdbPairingRequiredException;
import io.github.muntashirakon.adb.AdbStream;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

final class AdbClient implements AutoCloseable {
 static final List<Integer> calls=new CopyOnWriteArrayList<>();
 static int good=22222, rejected;
 static boolean pairingAccepted=true;

 AdbClient(Context c,boolean pairing){}
 boolean pair(String host,int port,String code){return pairingAccepted;}
 void setTimeout(long timeout,TimeUnit unit){}
 boolean connectLocal(int port)throws IOException,AdbPairingRequiredException{
  calls.add(port);
  if(port==rejected)throw new AdbPairingRequiredException("Fixture rejected saved pairing");
  if(port!=good)throw new IOException("Fixture stale port");
  return true;
 }
 AdbStream openStream(String service){return new AdbStream();}
 @Override public void close()throws IOException{}
}''',
'io/github/muntashirakon/adb/AdbStream.java':'''package io.github.muntashirakon.adb;import java.io.*;import org.json.*;import java.util.UUID;public class AdbStream implements AutoCloseable {public InputStream openInputStream(){return new ByteArrayInputStream(new byte[0]);}public OutputStream openOutputStream(){return new ByteArrayOutputStream(){public void flush()throws IOException{try{String s=toString("UTF-8");JSONObject q=new JSONObject(s.substring(s.indexOf('{'),s.indexOf('}')+1));String d=new JSONObject().put("protocol",18).put("port",12345).put("pid",1234).put("epoch",UUID.randomUUID().toString()).put("application_id","com.igareck.antidpi").toString();com.igareck.antidpi.AdbRuntimeHarness.reply(q,d);}catch(Exception e){throw new IOException(e);}}};}public void close()throws IOException{}}''',
'com/igareck/antidpi/AdbRuntimeHarness.java':r'''package com.igareck.antidpi;
import android.content.Context;import android.os.*;import android.provider.Settings;import java.util.*;import java.util.concurrent.*;import java.util.function.*;import org.json.*;
public class AdbRuntimeHarness {
 static int checks;static Context c;static int usbBoots;static void check(boolean ok,String s){checks++;if(!ok)throw new AssertionError(s);}
 static void await(BooleanSupplier p)throws Exception{long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);while(!p.getAsBoolean()){if(System.nanoTime()>until)throw new AssertionError("Fixture timeout");Thread.sleep(5);}}
 public static void reply(JSONObject q,String d)throws Exception{
  String cap=q.getString("capability"),nonce=q.getString("bootstrap_nonce");
  if(q.optBoolean("configure_usb")){
   Bundle status=new Bundle();
   status.putString("capability",cap);status.putString("nonce",nonce);
   status.putBoolean("debug_enabled",true);status.putBoolean("can_restore_current",true);status.putBoolean("readable",true);
   status.putLong("current",usbBoots==0?4:0);
   Bundle plan=EmbeddedAdb.usbModeCall("plan",status);
   if(usbBoots++==0){
    check(plan.getBoolean("write")&&plan.getLong("target")==0,"Manual Wi-Fi activation did not start the requested write");
    AdbClient.good=33333;SystemProperties.port="33333";
    return; // adbd and this stream disappear before the verification reply
   }
   check(!plan.getBoolean("write")&&plan.getLong("target")==0,"Wi-Fi reconnect repeated the USB write");
   EmbeddedAdb.usbModeCall("verify",status);
  }
  EmbeddedAdb.bootstrapReply(nonce,d,AdbBootstrap.proof(cap,nonce,d));
 }
 static void reset(){AdbClient.calls.clear();Settings.Global.history.clear();Settings.Global.value=1;Settings.Global.revive=false;Settings.Global.denied=false;SystemProperties.port="";c.permission=true;c.cm.wifi=true;PacketBridge.active=false;AutoActivation.configure(c,true);c.getSharedPreferences("embedded_adb",0).edit().putInt("last_connect_port",11111).putInt("connect_port",0).apply();}
 static void reject(Callable<String> op,String text)throws Exception{boolean failed=false;try{op.call();}catch(Exception expected){failed=true;}check(failed,text);}
 static CompletableFuture<String> run(boolean requested,BooleanSupplier keep){return CompletableFuture.supplyAsync(()->{try{return EmbeddedAdb.launchWorker(requested,keep);}catch(Exception e){throw new CompletionException(e);}});}
 static void discoverConnection(int port)throws Exception{
  EmbeddedAdb.search();
  android.net.nsd.NsdServiceInfo service=new android.net.nsd.NsdServiceInfo();
  service.name="adb-fixture";service.type="_adb-tls-connect._tcp.";
  service.host=java.net.InetAddress.getLoopbackAddress();service.port=port;
  c.nsd.listeners.get(c.nsd.listeners.size()-1).onServiceFound(service);
  check(EmbeddedAdb.connectPort()==port,"Fixture did not discover the local ADB connection");
 }
 static void rejectPairing(boolean userRequested)throws Exception{
  try{
   EmbeddedAdb.launchWorker(userRequested);
   throw new AssertionError("Activation accepted rejected authorization");
  }catch(EmbeddedAdb.PairingRequiredException expected){
   EmbeddedAdb.failed("launch",expected);
   check(EmbeddedAdb.PAIRING_REQUIRED.equals(EmbeddedAdb.status())
       &&EmbeddedAdb.detail().contains("новым кодом"),"Activation did not explain how to pair again");
  }
 }
 public static void main(String[] args)throws Exception{
  c=new Context();EmbeddedAdb.init(c);EmbeddedAdb.pair(12345,"123456");
  reset();c.cm.wifi=true;c.wifi.station=()->false;
  reject(()->EmbeddedAdb.launchWorker(true),"Wi-Fi transport without station association admitted launch");
  check(AdbClient.calls.isEmpty()&&Settings.Global.history.isEmpty()&&c.wifi.starts==0,"No-Wi-Fi launch touched settings, ports, or hotspot");
  c.wifi.station=()->c.cm.wifi;
  reset();Settings.Global.revive=true;String d=EmbeddedAdb.launchWorker(true);
  check(new JSONObject(d).getInt("protocol")==18,"Recovery did not verify normal bootstrap");
  check(Settings.Global.history.equals(Arrays.asList(0,1)),"Stale enabled state was not cycled once");
  check(Collections.frequency(AdbClient.calls,11111)==1&&AdbClient.calls.contains(22222),"Recovery repeated cached port or missed fresh endpoint");
  check(c.getSharedPreferences("embedded_adb",0).getInt("last_connect_port",0)==22222,"Verified port not saved");
  check(EmbeddedAdb.paired()&&!EmbeddedAdb.busy()&&!EmbeddedAdb.searching(),"Recovery lost pairing or leaked operation");
  reset();SystemProperties.port="22222";EmbeddedAdb.configure(0,12346);EmbeddedAdb.launchWorker(true);
  check(AdbClient.calls.equals(Arrays.asList(12346,22222)),"Manual failure blocked system TLS hint");
  check(Settings.Global.history.isEmpty(),"Working endpoint was needlessly restarted");
  SystemProperties.port="garbage";check(AdbPorts.systemPort()==0,"Malformed property accepted");SystemProperties.port="-1";check(AdbPorts.systemPort()==0,"Server-failure property accepted");
  reset();c.permission=false;reject(()->EmbeddedAdb.launchWorker(true),"No-endpoint operation unexpectedly succeeded");
  check(Settings.Global.history.isEmpty()&&Collections.frequency(AdbClient.calls,11111)==1,"Permission denial caused writes or cached-port loop");
  reset();AutoActivation.configure(c,false);reject(()->EmbeddedAdb.launchWorker(true),"Disabled reset unexpectedly produced endpoint");check(Settings.Global.history.isEmpty(),"Disabled auto-debug setting ignored");
  reset();CompletableFuture<String> cancel=run(true,()->Settings.Global.history.isEmpty());reject(()->cancel.get(5,TimeUnit.SECONDS),"Cancellation during reset ignored");
  check(Settings.Global.history.equals(Arrays.asList(0))&&!EmbeddedAdb.busy(),"Cancelled reset re-enabled debugging or left busy state");
  reset();Settings.Global.revive=true;
  reject(()->EmbeddedAdb.launchWorker(false),"Background recovery cycled stale enabled debugging");
  check(Settings.Global.history.isEmpty()&&Collections.frequency(AdbClient.calls,11111)==1,"Background recovery rewrote settings or repeated the stale port");
  reset();c.cm.wifi=false;Settings.Global.value=0;
  reject(()->EmbeddedAdb.launchWorker(true),"Launch without Wi-Fi unexpectedly succeeded");
  check(Settings.Global.history.isEmpty()&&AdbClient.calls.isEmpty()&&c.wifi.starts==0,"Launch without Wi-Fi modified state");
  c.cm.wifi=true;Settings.Global.revive=true;
  check(new JSONObject(EmbeddedAdb.launchWorker(false)).getInt("protocol")==18,"Return of connected Wi-Fi did not recover");
  check(Settings.Global.history.equals(Arrays.asList(1)),"Background recovery cycled an already-sufficient Wi-Fi state");
  check(!EmbeddedAdb.busy()&&!EmbeddedAdb.searching(),"Wi-Fi startup leaked activation resources");
  reset();SystemProperties.port="22222";UsbModeChange.enable(c,true);
  EmbeddedAdb.launchWorker(false,()->true,true);
  check(usbBoots==2&&AdbClient.calls.equals(Arrays.asList(22222,33333)),
      "Automatic Wi-Fi activation failed to reconnect to the new TLS endpoint");
  check(UsbModeChange.hasBackup(c)&&UsbModeChange.APPLIED.equals(UsbModeChange.result(c)),
      "Wi-Fi retry did not keep the backup and verify the applied mode");
  reset();AdbClient.rejected=40501;AppLog.lines.clear();discoverConnection(40501);
  rejectPairing(false);
  check(AdbClient.calls.equals(Arrays.asList(40501,11111))&&Settings.Global.history.isEmpty(),
      "Rejected pairing repeatedly connected or reset wireless debugging");
  check(EmbeddedAdb.paired()&&new JSONObject(EmbeddedAdb.snapshot()).getBoolean("pairing_required"),
      "Pairing failure lost the local identity or omitted its diagnostic state");
  check(AppLog.lines.stream().anyMatch(line->line.startsWith("ADB_PAIRING_REQUIRED:"))
      &&AppLog.lines.stream().noneMatch(line->line.startsWith("ADB_ENDPOINT_TIMEOUT:")),
      "Rejected pairing was logged as missing port");
  check(!EmbeddedAdb.backgroundLaunchAllowed()&&!EmbeddedAdb.busy()&&!EmbeddedAdb.searching(),
      "Pairing failure retained an automatic launch or leaked activation resources");
  rejectPairing(false);
  check(AdbClient.calls.size()==2,"Background retry reopened a connection before re-pairing");
  AdbClient.pairingAccepted=false;
  try{EmbeddedAdb.pair(12345,"123456");throw new AssertionError("Rejected code accepted");}
  catch(java.io.IOException expected){check(EmbeddedAdb.pairingRequired(),"Rejected code resumed recovery");}
  AdbClient.pairingAccepted=true;EmbeddedAdb.pair(12345,"123456");
  check(!EmbeddedAdb.pairingRequired()&&EmbeddedAdb.backgroundLaunchAllowed(),"Successful pairing did not resume recovery");
  AdbClient.good=22222;SystemProperties.port="22222";AdbClient.calls.clear();discoverConnection(40501);
  EmbeddedAdb.launchWorker(false);
  check(AdbClient.calls.equals(Arrays.asList(40501,22222))&&!EmbeddedAdb.pairingRequired(),
      "Rejected discovery candidate blocked a working system hint");
  reset();AdbClient.rejected=11111;
  reject(()->EmbeddedAdb.launchWorker(false),"Unverified cached port activated successfully");
  check(!EmbeddedAdb.pairingRequired(),"A cached port alone suspended automatic activation");
  reset();AdbClient.rejected=40501;SystemProperties.port="40501";
  rejectPairing(true);
  check(EmbeddedAdb.pairingRequired(),"System ADB TLS hint did not report pairing failure");
  SystemProperties.port="22222";EmbeddedAdb.launchWorker(true);
  check(!EmbeddedAdb.pairingRequired(),"A manually verified ADB TLS connection did not resume recovery");
  System.out.println(new JSONObject().put("passed",true).put("checks",checks).put("production_embedded_adb_recovery",true).put("android_adbd","explicit fixtures; scaled clock").put("physical_samsung_tested",false));
 }
}'''}
for n,t in fixtures.items():f=out/'fixtures'/n;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(t);files[n]=f
prod=r/'app/src/main/java/com/igareck/antidpi'
src=list(files.values())+[prod/n for n in ['EmbeddedAdb.java','AdbBootstrap.java','AutoActivation.java','UsbActivationProvider.java','UsbModeChange.java','WorkerChannel.java','WirelessDebugging.java','AdbDiscovery.java','AdbDiscoveryState.java','AdbPorts.java','WorkerFailure.java','AppIdentity.java','ActivationPermission.java']]
src.append(r/'vendor/libadb-android/libadb/src/main/java/io/github/muntashirakon/adb/AdbPairingRequiredException.java')
subprocess.run([a.jdk+'/bin/javac','-encoding','UTF-8','-cp',a.json_jar,'-d',str(out),*map(str,src)],check=True)
run=subprocess.run([a.jdk+'/bin/java','-cp',str(out)+':'+a.json_jar,'com.igareck.antidpi.AdbRuntimeHarness'],capture_output=True,text=True,timeout=30)
(out/'stdout.log').write_text(run.stdout);(out/'stderr.log').write_text(run.stderr)
if run.returncode:raise RuntimeError(run.stderr)
v=json.loads(run.stdout.strip().splitlines()[-1]);(out/'result.json').write_text(json.dumps(v,indent=2)+'\n');print(json.dumps(v,indent=2))
