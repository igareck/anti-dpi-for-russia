package com.igareck.antidpi;

import android.content.Context;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

final class EmbeddedAdb {
 static volatile boolean paired,busy,pairingRequired;
 static volatile int port;
 static int cancelled;
 static volatile CountDownLatch gate;

 static void init(Context c){}
 static boolean paired(){return paired;}
 static boolean pairingRequired(){return pairingRequired;}
 static boolean busy(){return busy;}
 static int pairPort(){return port;}
 static String detail(){return "fixture";}
 static String status(){return "fixture";}
 static void search(){}
 static void endSearch(){}
 static void cancel(){cancelled++;if(gate!=null)gate.countDown();}
 static void failed(String op,Throwable e){}
 static void restoreUsbMode(boolean usb){}
 static void pair(int port,String code)throws Exception{
  if(gate!=null)gate.await(2,TimeUnit.SECONDS);
  paired=true;
 }
}
