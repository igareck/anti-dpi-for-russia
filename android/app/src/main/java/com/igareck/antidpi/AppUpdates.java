/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.util.Arrays;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;

final class AppUpdates {
    static final String INSTALL_RESULT = AppIdentity.PACKAGE_NAME + ".INSTALL_UPDATE_RESULT";
    static final long STATUS_LIFETIME = 60 * 60 * 1000L;
    enum Stage { IDLE, CHECKING, CURRENT, AVAILABLE, DOWNLOADING, DOWNLOADED, INSTALLING, INSTALLED, ERROR }
    enum Failure { NONE, CHECK, RATE_LIMIT, FORBIDDEN, NO_APK, NEWER_ANDROID, DOWNLOAD, SIGNER, INSTALL, CANCELLED }
    static final class Status {
        final Stage stage;
        final String version;
        final int progress;
        final Failure failure;

        Status(Stage stage, String version, int progress, Failure failure) {
            this.stage = stage;
            this.version = version;
            this.progress = progress;
            this.failure = failure;
        }

        boolean busy() {
            return stage == Stage.CHECKING || stage == Stage.DOWNLOADING || stage == Stage.INSTALLING;
        }
    }

    private static AppUpdates instance;
    private final Context context;
    private final PackageManager packages;
    private final SharedPreferences preferences;
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final File staging;
    private Status status;
    private long shownAt;
    private long checkRetryAt;
    private UpdateRelease release;
    private UpdateRelease.CheckResult lastCheck;
    private int session = -1;
    private boolean installAfterDownload;
    private Intent confirmation;

    static synchronized AppUpdates of(Context context) {
        if (instance == null) instance = new AppUpdates(context.getApplicationContext());
        return instance;
    }

    private AppUpdates(Context context) {
        this.context = context;
        packages = context.getPackageManager();
        preferences = context.getSharedPreferences("app_updates", Context.MODE_PRIVATE);
        staging = new File(context.getCacheDir(), "igareck_update.apk");
        status = new Status(Stage.IDLE, "", 0, Failure.NONE);
        try {
            shownAt = preferences.getLong("shown_at", 0);
            checkRetryAt = preferences.getLong("check_retry_at", 0);
            String candidate = preferences.getString("release", "");
            if (!candidate.isEmpty()) release = UpdateRelease.restore(candidate);
            session = preferences.getInt("session", -1);
            status = new Status(Stage.valueOf(preferences.getString("stage", "IDLE")),
                    preferences.getString("version", ""), 0,
                    Failure.valueOf(preferences.getString("failure", "NONE")));
            recoverInstall();
            if (status.stage == Stage.CHECKING || status.stage == Stage.DOWNLOADING
                    || status.stage == Stage.DOWNLOADED && !staging.isFile()) clear();
            expire();
        } catch (JSONException | RuntimeException e) {
            AppLog.error("Restore update status", e);
            clear();
        }
    }

    synchronized Status status() {
        expire();
        return status;
    }

    synchronized long checkRetryAt() {
        return checkRetryAt > System.currentTimeMillis() ? checkRetryAt : 0;
    }

    synchronized void check() {
        if (status().busy() || checkRetryAt() != 0) return;
        release = null;
        checkRetryAt = 0;
        staging.delete();
        change(Stage.CHECKING, "", Failure.NONE);
        UpdateRelease.CheckResult previous = lastCheck;
        work.execute(() -> {
            try {
                UpdateRelease.CheckResult checked = UpdateRelease.latest(context.getPackageName(), previous);
                UpdateRelease found = checked.release;
                long local = code(installed(0));
                synchronized (this) {
                    lastCheck = checked;
                    release = found;
                    if (found == null) change(Stage.ERROR, "", Failure.NO_APK);
                    else if (found.code <= local) change(Stage.CURRENT, found.name, Failure.NONE);
                    else if (found.minSdk > Build.VERSION.SDK_INT) change(Stage.ERROR, found.name, Failure.NEWER_ANDROID);
                    else change(Stage.AVAILABLE, found.name, Failure.NONE);
                }
            } catch (UpdateRelease.HttpFailure e) {
                synchronized (this) {
                    checkRetryAt = e.retryAt;
                    Failure failure = checkRetryAt != 0 ? Failure.RATE_LIMIT
                            : e.status == HttpURLConnection.HTTP_FORBIDDEN ? Failure.FORBIDDEN : Failure.CHECK;
                    fail("Check for updates", failure, e);
                }
            } catch (Exception e) {
                fail("Check for updates", Failure.CHECK, e);
            }
        });
    }

    synchronized void download() {
        if (status().stage != Stage.AVAILABLE || release == null) return;
        UpdateRelease candidate = release;
        change(Stage.DOWNLOADING, candidate.name, Failure.NONE);
        work.execute(() -> {
            try {
                candidate.download(staging, this::progress);
                verifyArchive(candidate);
                synchronized (this) {
                    installAfterDownload = true;
                    change(Stage.DOWNLOADED, candidate.name, Failure.NONE);
                }
            } catch (SecurityException e) {
                staging.delete();
                fail("Verify update signature", Failure.SIGNER, e);
            } catch (Exception e) {
                staging.delete();
                fail("Download update", Failure.DOWNLOAD, e);
            }
        });
    }

    private synchronized void progress(int percent) {
        if (status.stage == Stage.DOWNLOADING) {
            status = new Status(Stage.DOWNLOADING, status.version, percent, Failure.NONE);
        }
    }

    synchronized boolean takeInstallAfterDownload() {
        if (status().stage != Stage.DOWNLOADED || !installAfterDownload) return false;
        installAfterDownload = false;
        return true;
    }

    synchronized Intent takeConfirmation() {
        Intent result = confirmation;
        confirmation = null;
        return result;
    }

    synchronized void install() {
        if (status().stage != Stage.DOWNLOADED || release == null || !packages.canRequestPackageInstalls()) return;
        UpdateRelease candidate = release;
        change(Stage.INSTALLING, candidate.name, Failure.NONE);
        work.execute(() -> install(candidate));
    }

    private void install(UpdateRelease candidate) {
        PackageInstaller installer = packages.getPackageInstaller();
        int opened = -1;
        try {
            verifyArchive(candidate);
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(context.getPackageName());
            params.setSize(candidate.size);
            if (Build.VERSION.SDK_INT >= 31) {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
            }
            opened = installer.createSession(params);
            try (PackageInstaller.Session install = installer.openSession(opened)) {
                try (FileInputStream input = new FileInputStream(staging);
                        OutputStream output = install.openWrite("base.apk", 0, candidate.size)) {
                    byte[] buffer = new byte[32768];
                    for (int count; (count = input.read(buffer)) != -1;) output.write(buffer, 0, count);
                    install.fsync(output);
                }
                synchronized (this) {
                    session = opened;
                    if (!save().commit()) throw new IOException("Unable to keep update receipt");
                }
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                Intent result = new Intent(context, UpdateReceiver.class).setAction(INSTALL_RESULT)
                        .putExtra("update_session", opened);
                PendingIntent receipt = PendingIntent.getBroadcast(context, opened, result, flags);
                install.commit(receipt.getIntentSender());
            }
        } catch (Exception e) {
            if (opened >= 0) {
                try { installer.abandonSession(opened); } catch (RuntimeException ignored) {}
            }
            fail("Install update", Failure.INSTALL, e);
        }
    }

    synchronized void onInstallerResult(Intent result) {
        if (status.stage != Stage.INSTALLING || session < 0
                || result.getIntExtra("update_session", -1) != session) return;
        int code = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (code == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            confirmation = result.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirmation == null) fail("Missing update confirmation", Failure.INSTALL, null);
        } else if (code == PackageInstaller.STATUS_SUCCESS) {
            recoverInstall();
        } else {
            fail("Android installer result " + code,
                    code == PackageInstaller.STATUS_FAILURE_ABORTED ? Failure.CANCELLED : Failure.INSTALL, null);
        }
    }

    synchronized void recoverInstall() {
        if (status.stage != Stage.INSTALLING || release == null) return;
        try {
            PackageInfo app = installed(0);
            if (code(app) >= release.code) {
                confirmation = null;
                session = -1;
                staging.delete();
                change(Stage.INSTALLED, app.versionName, Failure.NONE);
            } else if (session < 0 || packages.getPackageInstaller().getSessionInfo(session) == null) {
                fail("Update install session interrupted", Failure.INSTALL, null);
            }
        } catch (PackageManager.NameNotFoundException e) {
            fail("Read the installed version", Failure.INSTALL, e);
        }
    }

    private PackageInfo installed(int flags) throws PackageManager.NameNotFoundException {
        return packages.getPackageInfo(context.getPackageName(), flags);
    }

    static long code(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : Integer.toUnsignedLong(info.versionCode);
    }

    private void verifyArchive(UpdateRelease candidate) throws Exception {
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        // Older Android archive parsers collect certificates only with GET_SIGNATURES.
        PackageInfo archive = packages.getPackageArchiveInfo(
                staging.getAbsolutePath(), flags | PackageManager.GET_SIGNATURES);
        PackageInfo app = installed(flags);
        if (archive == null || !app.packageName.equals(archive.packageName)
                || code(archive) != candidate.code || code(archive) <= code(app)
                || !candidate.name.equals(archive.versionName) || archive.applicationInfo == null
                || archive.applicationInfo.minSdkVersion > Build.VERSION.SDK_INT || staging.length() != candidate.size) {
            throw new IOException("Downloaded APK does not match the newer compatible release");
        }
        Signature[] existing = signers(app), downloaded = signers(archive);
        if (existing == null || existing.length == 0 || downloaded == null
                || !new HashSet<>(Arrays.asList(existing)).equals(new HashSet<>(Arrays.asList(downloaded)))) {
            throw new SecurityException("Update APK signing certificate differs from installed APK");
        }
    }

    private static Signature[] signers(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= 28) {
            return info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
        }
        return info.signatures;
    }

    synchronized void fail(String event, Failure failure, Exception error) {
        if (error == null) AppLog.line("UPDATES", event);
        else AppLog.error(event, error);
        confirmation = null;
        abandonPendingInstall();
        staging.delete();
        change(Stage.ERROR, status.version, failure);
    }

    private void expire() {
        if (status.stage == Stage.IDLE || status.stage == Stage.DOWNLOADING || status.stage == Stage.CHECKING) return;
        long age = System.currentTimeMillis() - shownAt;
        if (age >= STATUS_LIFETIME || age < 0) {
            abandonPendingInstall();
            clear();
        }
    }

    private void abandonPendingInstall() {
        int previous = session;
        session = -1;
        if (previous >= 0) {
            try { packages.getPackageInstaller().abandonSession(previous); } catch (RuntimeException ignored) {}
        }
    }

    private void clear() {
        session = -1;
        release = null;
        confirmation = null;
        installAfterDownload = false;
        staging.delete();
        change(Stage.IDLE, "", Failure.NONE);
    }

    private void change(Stage stage, String version, Failure failure) {
        status = new Status(stage, version, 0, failure);
        shownAt = System.currentTimeMillis();
        save().apply();
    }

    private SharedPreferences.Editor save() {
        String data = "";
        if (release != null) {
            try { data = release.serialize(); }
            catch (JSONException e) { AppLog.error("Store update metadata", e); }
        }
        return preferences.edit().putString("stage", status.stage.name()).putString("version", status.version)
                .putString("failure", status.failure.name()).putLong("shown_at", shownAt)
                .putLong("check_retry_at", checkRetryAt).putString("release", data).putInt("session", session);
    }
}
