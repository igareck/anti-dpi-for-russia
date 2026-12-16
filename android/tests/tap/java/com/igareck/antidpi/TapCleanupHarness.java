package com.igareck.antidpi;
import android.content.Context;import android.os.Build;import android.os.ParcelFileDescriptor;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import org.json.*;
/** Actual TapSession cleanup, fault-injected manager methods and descriptor. */
public class TapCleanupHarness {
 public static class Tether {int calls;boolean fail;public void stopTethering(int kind)throws Exception{calls++;if(fail){fail=false;throw new java.io.IOException("stop tether failed once");}}}
 public static class Request {int calls;boolean fail;public void release()throws Exception{calls++;if(fail){fail=false;throw new java.io.IOException("release failed once");}}}
 public static class Ethernet {int calls;boolean fail;public void setIncludeTestInterfaces(boolean include)throws Exception{calls++;if(fail){fail=false;throw new java.io.IOException("restore failed once");}}}
 static void set(Object object,String field,Object value)throws Exception{Field f=object.getClass().getDeclaredField(field);f.setAccessible(true);f.set(object,value);}
 static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
 public static final class InterfaceList {
  private final List<String> names;
  InterfaceList(List<String> names){this.names=names;}
  public List<String> getInterfaceList(){return names;}
 }
 private static boolean tapPreflightAllows(int sdk, Object manager, String... names)throws Exception {
  int original=Build.VERSION.SDK_INT;
  Build.VERSION.SDK_INT=sdk;
  try{
   TapSession tap=new TapSession(new Context(),null,()->names);
   set(tap,"ethernetManager",manager);
   Method check=TapSession.class.getDeclaredMethod("refuseExistingEthernetOrTap");check.setAccessible(true);
   try{check.invoke(tap);return true;}
   catch(InvocationTargetException e){if(e.getCause() instanceof IOException)return false;throw e;}
  }finally{Build.VERSION.SDK_INT=original;}
 }
 static int checkEthernetPreflight()throws Exception {
  InterfaceList empty=new InterfaceList(Collections.emptyList());
  InterfaceList managed=new InterfaceList(Collections.singletonList("eth0"));
  check(tapPreflightAllows(35,empty,"eth0"),"Unmanaged virtual Ethernet prevented TAP startup");
  check(!tapPreflightAllows(35,managed,"eth0"),"Managed Ethernet reached tethered interface selection");
  check(!tapPreflightAllows(35,empty,"testtap6"),"Existing test interface reached tethered interface selection");
  check(!tapPreflightAllows(35,new Object(),"eth0"),"Missing inventory query weakened Ethernet safety");
  check(!tapPreflightAllows(35,new Object(),"usb1"),"Missing inventory query weakened USB Ethernet safety");
  check(!tapPreflightAllows(30,empty,"eth0"),"Android 11 guard changed");
  check(tapPreflightAllows(30,new Object(),"wlan0"),"Android 11 Wi-Fi-only setup rejected");
  return 7;
 }
 public static void main(String[] args)throws Exception{
  JSONArray cases=new JSONArray();
  for(int failure=0;failure<4;failure++){
   TapSession tap=new TapSession(new Context());Tether tether=new Tether();Request request=new Request();Ethernet eth=new Ethernet();ParcelFileDescriptor fd=new ParcelFileDescriptor();
   tether.fail=failure==0;request.fail=failure==1;eth.fail=failure==2;fd.fail=failure==3;
   set(tap,"tetheringManager",tether);set(tap,"tetherRequested",true);set(tap,"tetheredInterfaceRequest",request);
   set(tap,"ethernetManager",eth);set(tap,"testInterfacesIncluded",true);set(tap,"tapFd",fd);set(tap,"tapName","testtap9");
   tap.close();check(!new JSONObject(tap.progress()).getBoolean("cleanup_ok"),"False first acknowledgement");
   tap.close();check(new JSONObject(tap.progress()).getBoolean("cleanup_ok"),"Failed resource was not retried");
   check(tether.calls==(failure==0?2:1)&&request.calls==(failure==1?2:1)&&eth.calls==(failure==2?2:1)&&fd.calls==(failure==3?2:1),"Successful operations were repeated or failed operation lost");
   tap.close();check(new JSONObject(tap.progress()).getBoolean("cleanup_ok"),"Idempotent third cleanup failed");
   cases.put(new JSONObject().put("failed_operation",failure).put("passed",true));
  }
  System.out.println(new JSONObject().put("passed",true).put("count",cases.length()).put("tests",cases).put("scope","Actual TapSession.cleanupAll and close; Android manager/descriptor fixtures, no device tethering claim."));
 }
}
