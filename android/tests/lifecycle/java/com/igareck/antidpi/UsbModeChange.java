package com.igareck.antidpi;

import android.content.Context;
import android.content.SharedPreferences;

/** Stored USB profile at the boundary between the bridge and Android settings. */
final class UsbModeChange {
 static SharedPreferences prefs(Context context) {
  return context.getSharedPreferences("system_usb_mode", Context.MODE_PRIVATE);
 }
 static UsbModeChange activation(Context c,boolean configure){
  return configure&&prefs(c).getBoolean("enabled",true)?new UsbModeChange():null;
 }
 static void recordActivation(Context c,boolean enabled){prefs(c).edit().putBoolean("last_activation_enabled",enabled).apply();}
 static long savedProfile(Context c){return prefs(c).getLong("original",-1);}
 static boolean returnPending(Context c){return savedProfile(c)>=0&&prefs(c).getBoolean("return_pending",false);}
 static void requestReturn(Context c){prefs(c).edit().putBoolean("return_pending",true).commit();}
 static boolean completeReturn(Context c,long observed){
  return observed>=0&&savedProfile(c)==observed&&prefs(c).edit().remove("original").remove("return_pending").commit();
 }
}
