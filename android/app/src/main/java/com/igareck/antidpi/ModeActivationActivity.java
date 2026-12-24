/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Continues a user action when the system battery dialog returns to this screen. */
abstract class ModeActivationActivity extends Activity {
    private static final String PENDING = "battery_pending_activation";
    private static final String WAITING = "battery_waiting_for_result";

    private String pendingActivation;
    private boolean waitingForResult;
    private boolean resumed;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            pendingActivation = state.getString(PENDING);
            waitingForResult = state.getBoolean(WAITING);
        }
    }

    final boolean deferForBatteryOffer(String activation) {
        if (pendingActivation != null) return true;
        if (!BatteryOptimization.shouldOffer(this)) return false;
        pendingActivation = activation;
        waitingForResult = true;
        if (BatteryOptimization.request(this)) return true;
        pendingActivation = null;
        waitingForResult = false;
        return false;
    }

    final boolean batteryOfferPendingFor(String activation) {
        return activation.equals(pendingActivation);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == BatteryOptimization.REQUEST) {
            BatteryOptimization.logResult(this);
            waitingForResult = false;
            continueWhenResumed();
        }
    }

    @Override protected void onPostResume() {
        super.onPostResume();
        resumed = true;
        continueWhenResumed();
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(PENDING, pendingActivation);
        state.putBoolean(WAITING, waitingForResult);
    }

    private void continueWhenResumed() {
        if (!resumed || waitingForResult || pendingActivation == null || isFinishing()) return;
        String activation = pendingActivation;
        pendingActivation = null;
        completeActivation(activation);
    }

    abstract void completeActivation(String activation);
}
