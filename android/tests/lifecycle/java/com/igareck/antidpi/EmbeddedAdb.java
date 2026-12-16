package com.igareck.antidpi;
import android.content.Context;
import rikka.shizuku.Shizuku;
/** Explicit ADB/Android bootstrap boundary for existing resource race fixtures. */
final class EmbeddedAdb {
 static Context context=new Context();
 static void init(Context owner){context=owner.getApplicationContext();}
 static Context appContext(){return new Context();}
 static String launchWorker(boolean offline,java.util.function.BooleanSupplier keep)throws Exception{if(!keep.getAsBoolean())throw new java.util.concurrent.CancellationException();return launchWorker();}
 static boolean lastConfiguredUsb,lastUserRequested,lastWired;
 static String launchWorker(boolean requested,java.util.function.BooleanSupplier keep,UsbModeChange usbMode)throws Exception{
  lastConfiguredUsb=usbMode!=null;lastUserRequested=requested;lastWired=false;
  return launchWorker(requested,keep);
 }
 static String launchUsbWorker(UsbModeChange usbMode,java.util.function.BooleanSupplier keep)throws Exception{
  if(!keep.getAsBoolean())throw new java.util.concurrent.CancellationException();
  lastConfiguredUsb=usbMode!=null;lastUserRequested=true;lastWired=true;
  return launch(true);
 }
 static boolean busy(){return false;}
 static void cancel(){}
 static boolean networkReady(Context context){return !wifiDisconnected&&!debuggingOff;}
 static void restoreUsbMode(boolean usb,java.util.function.BooleanSupplier keep){
  if(!keep.getAsBoolean())throw new java.util.concurrent.CancellationException();
  UsbModeChange.completeReturn(context,UsbModeChange.savedProfile(context));
 }
 static boolean canActivate(){return Shizuku.available;}
 static boolean debuggingOff;
 static boolean wifiDisconnected;
 static boolean wifiConnected(){return !wifiDisconnected;}
 static int wirelessEnabled(){return debuggingOff?0:1;}
 static final class ActivationRequiredException extends java.io.IOException {
  ActivationRequiredException(){super("Сопряжение сохранено. Для запуска подключись к Wi-Fi или используй «Запуск через USB» с компьютера.");}
 }
 static boolean backgroundLaunchAllowed(){return Shizuku.available&&!debuggingOff;}
 static void activated(){}
 static void deactivated(){}
 static void failed(String op,Throwable e){}
 static String detail(){return "Embedded ADB fixture unavailable";}
 static String launchWorker()throws Exception{return launch(false);}
 private static String launch(boolean wired)throws Exception{
  Shizuku.binds++;
  if(!wired&&wifiDisconnected)throw new ActivationRequiredException();
  if(Shizuku.failNext){Shizuku.failNext=false;throw new java.io.IOException("Injected activation failure");}
  if(Shizuku.suppressNext){Shizuku.suppressNext=false;throw new java.io.IOException("Injected activation timeout");}
  return IWorkerLauncher.Stub.asInterface(Shizuku.target).launch(WorkerChannel.token());
 }
}
