package com.igareck.antidpi;
import java.util.concurrent.*;
import java.util.function.*;

final class PacketBridge {
 static volatile boolean alive, fail, savedWorker, rejectPairing;
 static volatile int launches, reattachCalls;
 static volatile CountDownLatch entered, release;

 static volatile int usbReturns;
 static void retryUsbReturn(BooleanSupplier keep){
  if(keep.getAsBoolean()&&UsbModeChange.pending){
   usbReturns++;
   UsbModeChange.pending=false;
  }
 }
 static boolean hasActiveWorker(){return alive;}
 static boolean reattachOnly(){
  reattachCalls++;
  if(savedWorker)alive=true;
  return alive;
 }
 static void restoreAutomatically(BooleanSupplier keep)throws Exception{
  launches++;
  if(entered!=null)entered.countDown();
  while(release!=null&&!release.await(5,TimeUnit.MILLISECONDS)){
   if(!keep.getAsBoolean())throw new CancellationException();
  }
  if(!keep.getAsBoolean())throw new CancellationException();
  if(fail)throw new java.io.IOException("fixture refused");
  if(rejectPairing){
   EmbeddedAdb.pairingRequired=true;
   throw new EmbeddedAdb.PairingRequiredException();
  }
  alive=true;
 }
}
