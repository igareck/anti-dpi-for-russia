/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Process;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

final class RootAccess {
    static final String SU_MISSING = "SU_MISSING";
    private static final String[] MANAGERS = {"com.topjohnwu.magisk", "me.weishu.kernelsu", "me.bmax.apatch"};
    private static final String DEBUG_SU_DIRECTORY = "/system/xbin";
    private static final int SHELL_GID = 2000;
    private enum SuEvidence { ABSENT, DEBUG_SHELL_ON_PATH, UNCERTAIN }

    private RootAccess() {}

    /** Passive check for the notice. Opening the screen never invokes su. */
    static boolean notDetected(Context context) {
        return inspectSu(context) != SuEvidence.UNCERTAIN;
    }

    static String launchFailure(Context context, IOException failure) {
        int errno = launchErrno(failure);
        if (errno == OsConstants.ENOENT && notDetected(context)) return SU_MISSING;
        if (errno == OsConstants.EACCES && inspectSu(context) == SuEvidence.DEBUG_SHELL_ON_PATH) {
            return SU_MISSING;
        }
        return "SU_UNAVAILABLE";
    }

    private static SuEvidence inspectSu(Context context) {
        String path = System.getenv("PATH");
        if (Process.myUid() == 0 || path == null || path.isEmpty() || managerMayBePresent(context)) {
            return SuEvidence.UNCERTAIN;
        }
        Set<String> pathDirectories = new LinkedHashSet<>(Arrays.asList(path.split(":", -1)));
        Set<String> directories = new LinkedHashSet<>(pathDirectories);
        directories.addAll(Arrays.asList("/system/bin", "/system/xbin", "/sbin", "/su/bin"));
        SuEvidence evidence = SuEvidence.ABSENT;
        for (String directory : directories) {
            if (!directory.startsWith("/")) return SuEvidence.UNCERTAIN;
            try {
                StructStat file = Os.lstat(directory + "/su");
                if (!isAospDebugSuDirectory(directory) || !OsConstants.S_ISREG(file.st_mode)
                        || !hasShellMode(file, 04750)) return SuEvidence.UNCERTAIN;
            } catch (ErrnoException e) {
                if (e.errno == OsConstants.ENOENT || e.errno == OsConstants.ENOTDIR) continue;
                if (e.errno != OsConstants.EACCES || !hasProtectedDebugSuDirectory(directory)) {
                    return SuEvidence.UNCERTAIN;
                }
            } catch (SecurityException e) {
                return SuEvidence.UNCERTAIN;
            }
            if (pathDirectories.contains(directory)) evidence = SuEvidence.DEBUG_SHELL_ON_PATH;
        }
        return evidence;
    }

    private static boolean isAospDebugSuDirectory(String directory) {
        return DEBUG_SU_DIRECTORY.equals(directory)
                && ("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE))
                && ("userdebug".equals(Build.TYPE) || "eng".equals(Build.TYPE))
                && ("Android".equals(Build.BRAND) || "generic".equals(Build.BRAND))
                && Build.PRODUCT.startsWith("sdk_") && "test-keys".equals(Build.TAGS);
    }

    private static boolean hasProtectedDebugSuDirectory(String directory) {
        if (!isAospDebugSuDirectory(directory)) return false;
        try {
            // Stock AOSP can restrict traversal of xbin itself, so the app can only stat the directory.
            StructStat parent = Os.lstat(directory);
            return OsConstants.S_ISDIR(parent.st_mode) && hasShellMode(parent, 0750);
        } catch (ErrnoException | SecurityException e) {
            return false;
        }
    }

    private static boolean hasShellMode(StructStat stat, int mode) {
        return stat.st_uid == 0 && stat.st_gid == SHELL_GID && (stat.st_mode & 07777) == mode;
    }

    private static int launchErrno(Throwable failure) {
        int untyped = 0;
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ErrnoException) return ((ErrnoException) cause).errno;
            String message = cause.getMessage();
            // libcore can wrap exec(2) errors in IOException without a typed errno.
            if (untyped == 0 && message != null) {
                if (message.startsWith("error=2,") || message.contains(": error=2,")) untyped = OsConstants.ENOENT;
                else if (message.startsWith("error=13,") || message.contains(": error=13,")) untyped = OsConstants.EACCES;
            }
        }
        return untyped;
    }

    @SuppressWarnings("deprecation")
    private static boolean managerMayBePresent(Context context) {
        PackageManager pm = context.getPackageManager();
        for (String manager : MANAGERS) {
            try {
                pm.getPackageInfo(manager, 0);
                return true;
            } catch (PackageManager.NameNotFoundException ignored) {
                // Another known manager may still be installed.
            } catch (SecurityException e) {
                return true;
            }
        }
        return false;
    }
}
