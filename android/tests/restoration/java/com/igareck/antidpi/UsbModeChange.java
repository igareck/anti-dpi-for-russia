package com.igareck.antidpi;

import android.content.Context;

final class UsbModeChange {
 static volatile boolean pending;
 static boolean returnPending(Context c){return pending;}
}
