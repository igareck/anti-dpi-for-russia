package com.igareck.antidpi;

import android.content.Context;
import java.io.IOException;

final class EmbeddedAdb {
 static final String PAIRING_REQUIRED="Требуется повторное сопряжение ADB";
 static volatile boolean pairingRequired;
 static boolean paired,busy,searching;
 static int wireless;

 static void init(Context c){}
 static boolean paired(){return paired;}
 static boolean pairingRequired(){return pairingRequired;}
 static boolean busy(){return busy;}
 static boolean searching(){return searching;}
 static int wirelessEnabled(){return wireless;}
 static boolean networkReady(Context c){
  return AutoActivation.wifiConnected(c)&&(wireless==1||(AutoActivation.automatic(c)&&AutoActivation.permission(c)));
 }

 static final class PairingRequiredException extends IOException {
  PairingRequiredException(){super("Fixture requires pairing again");}
 }
}
