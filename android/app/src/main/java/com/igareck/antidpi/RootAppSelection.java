/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Process;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class RootAppSelection {
    private static final String ENABLED = "app_selection_enabled";
    private static final String PACKAGES = "selected_app_packages";
    static final RootAppSelection SYSTEM = new RootAppSelection(false, Collections.emptySet());
    static final String EMPTY_MESSAGE = "Выберите хотя бы одно приложение из списка, либо отключите режим выбора приложений";
    static final String EMPTY_MESSAGE_EN = "Select at least one app from the list or turn off app selection";

    final boolean enabled;
    final Set<String> packages;

    RootAppSelection(boolean enabled, Set<String> packages) {
        this.enabled = enabled;
        this.packages = Collections.unmodifiableSet(new HashSet<>(packages));
    }

    static RootAppSelection read(Context context) {
        SharedPreferences settings = RootActivity.settings(context);
        return new RootAppSelection(settings.getBoolean(ENABLED, false),
                settings.getStringSet(PACKAGES, Collections.emptySet()));
    }

    static void save(Context context, boolean enabled, Set<String> packages) {
        RootActivity.settings(context).edit().putBoolean(ENABLED, enabled)
                .putStringSet(PACKAGES, new HashSet<>(packages)).apply();
    }

    static List<ApplicationInfo> availableApps(PackageManager manager) {
        List<ApplicationInfo> installed = manager.getInstalledApplications(0);
        Map<Integer, Integer> uidCounts = new HashMap<>();
        for (ApplicationInfo app : installed) {
            uidCounts.merge(app.uid, 1, Integer::sum);
        }
        List<ApplicationInfo> available = new ArrayList<>();
        for (ApplicationInfo app : installed) {
            if (app.enabled && Process.isApplicationUid(app.uid) && uidCounts.get(app.uid) == 1) {
                available.add(app);
            }
        }
        return available;
    }

    Map<String, Integer> resolve(PackageManager manager) {
        if (!enabled) return Collections.emptyMap();
        Map<String, Integer> resolved = new HashMap<>();
        for (String name : packages) {
            try {
                ApplicationInfo app = manager.getApplicationInfo(name, 0);
                if (!app.enabled || !Process.isApplicationUid(app.uid)) continue;
                // Netfilter sees the UID, so a package that shares it cannot be isolated.
                String[] owners = manager.getPackagesForUid(app.uid);
                if (owners != null && owners.length == 1 && name.equals(owners[0])) {
                    resolved.put(name, app.uid);
                }
            } catch (PackageManager.NameNotFoundException ignored) {
                // Uninstalled apps do not contribute a UID to the firewall rules.
            }
        }
        return resolved;
    }
}
