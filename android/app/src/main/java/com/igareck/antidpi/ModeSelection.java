/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.function.BooleanSupplier;

/** The selected mode, Root authorization, and ownership of a Root operation. */
final class ModeSelection {
    static final String STOP_ROOT = "Отключите Root режим на его экране, чтобы активировать обычный режим";
    static final String STOP_ORDINARY = "Для активации Root режима отключите сетевой модуль (обычный режим)";
    static final String STOP_ROOT_EN = "Turn off Root mode on its settings screen before enabling regular mode";
    static final String STOP_ORDINARY_EN = "Turn off the network module (regular mode) before enabling Root mode";
    private static final String MODE = "mode";
    private static final String ROOT = "root";
    private static final String ORDINARY = "ordinary";
    private static boolean rootClaimed;
    private static boolean rootActivated;
    private static int ordinaryOperations;

    static synchronized boolean rootSelected(Context context) {
        return rootClaimed || context != null && ROOT.equals(prefs(context).getString(MODE, ORDINARY));
    }

    static synchronized boolean rootClaimed() {
        return rootClaimed;
    }

    static synchronized boolean rootActivated() {
        return rootActivated;
    }

    static synchronized void setRootActivated(boolean active) {
        rootActivated = active;
    }

    static synchronized boolean chooseOrdinary(Context context) {
        if (rootClaimed || rootActivated) return false;
        if (rootSelected(context)) prefs(context).edit().putString(MODE, ORDINARY).apply();
        return true;
    }

    static synchronized boolean ordinaryInUse(BooleanSupplier active) {
        return ordinaryOperations != 0 || active.getAsBoolean();
    }

    static synchronized boolean claimRoot(Context context, BooleanSupplier ordinaryActive) {
        if (ordinaryInUse(ordinaryActive)) return false;
        if (!rootSelected(context)) prefs(context).edit().putString(MODE, ROOT).apply();
        rootClaimed = true;
        return true;
    }

    static synchronized void releaseRoot() {
        rootClaimed = false;
    }

    static synchronized boolean beginOrdinary(Context context) {
        if (rootSelected(context)) return false;
        ordinaryOperations++;
        return true;
    }

    static synchronized void endOrdinary() {
        ordinaryOperations--;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("work_mode", Context.MODE_PRIVATE);
    }

    private ModeSelection() {}
}
