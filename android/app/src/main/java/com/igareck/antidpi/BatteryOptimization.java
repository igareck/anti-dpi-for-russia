/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;

final class BatteryOptimization {
    static final int REQUEST = 44;
    private static final String OFFER = "offer_exemption";
    private static final String FIRST_OPEN_CHECKED = "first_open_checked";

    private BatteryOptimization() {}

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("battery_optimization", Context.MODE_PRIVATE);
    }

    static boolean offerEnabled(Context context) {
        return preferences(context).getBoolean(OFFER, true);
    }

    static void setOfferEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(OFFER, enabled).apply();
    }

    static boolean isExempt(Context context) {
        PowerManager power = context.getSystemService(PowerManager.class);
        return power != null && power.isIgnoringBatteryOptimizations(context.getPackageName());
    }

    static boolean shouldOffer(Context context) {
        return offerEnabled(context) && !isExempt(context);
    }

    static boolean request(Activity activity) {
        if (isExempt(activity)) return false;
        Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.fromParts("package", activity.getPackageName(), null));
        try {
            activity.startActivityForResult(intent, REQUEST);
            return true;
        } catch (ActivityNotFoundException | SecurityException error) {
            AppLog.error("Request battery optimization exemption", error);
            return false;
        }
    }

    static void offerOnFirstOpen(Activity activity) {
        SharedPreferences preferences = preferences(activity);
        if (preferences.getBoolean(FIRST_OPEN_CHECKED, false)) return;
        preferences.edit().putBoolean(FIRST_OPEN_CHECKED, true).apply();
        if (!shouldOffer(activity)) return;
        try {
            PackageInfo installed = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            if (installed.firstInstallTime == installed.lastUpdateTime) request(activity);
        } catch (PackageManager.NameNotFoundException error) {
            AppLog.error("Check AntiDPI installation time", error);
        }
    }

    static void logResult(Context context) {
        AppLog.line("BATTERY", "Battery optimization exemption granted=" + isExempt(context));
    }
}
