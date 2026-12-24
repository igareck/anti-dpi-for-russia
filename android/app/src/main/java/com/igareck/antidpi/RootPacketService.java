/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.TreeSet;
import org.json.JSONException;
import org.json.JSONObject;

public final class RootPacketService extends Service implements RootSession.Callbacks {
    static final String START = "root.start", STOP = "root.stop";
    private static final String ACTIVATE = "root.activate", DEACTIVATE = "root.deactivate";
    private static final String SCAN = "root.scan", SCAN_STOP = "root.scan_stop";
    static final String PORTS = "root.ports", PROFILE = "root.profile", MODE = "root.mode";
    private static final String UDP_PORTS = "root.udp_ports", QUIC = "root.quic", DISCORD = "root.discord";
    private static final int NOTIFICATION = 61;
    private static final String CHANNEL = "igareck_root";
    private static final long COUNTER_LOG_INTERVAL_MS = 15_000;
    private static final long CONTROL_TIMEOUT_MS = 10_000;
    private static final long CONTROL_RETRY_MS = 15_000;
    static final int IDLE = 0, CHECKING = 1, WAITING = 2, RUNNING = 3, STOPPING = 4, ERROR = 5,
            FIREWALL_WAIT = 6, APPLYING = 7, ACTIVATING = 8, ROOT_REQUIRED = 9;

    private static final class Request {
        final RootPorts ports, udpPorts;
        final Catalogue.Recipe recipe;
        final int mode;
        final String quic, discord;
        final RootAppSelection apps;

        Request(RootPorts ports, RootPorts udpPorts, Catalogue.Recipe recipe, int mode, String quic, String discord,
                RootAppSelection apps) {
            this.ports = ports;
            this.udpPorts = udpPorts;
            this.recipe = recipe;
            this.mode = mode;
            this.quic = quic;
            this.discord = discord;
            this.apps = apps;
        }

    }

    static final class Status {
        final int phase, mode;
        final RootPorts ports, udpPorts;
        final Catalogue.Recipe recipe;
        final String iface, count, bytes, selinux, error;
        final String quic, discord;
        final WebTarget websiteTarget;

        Status(int phase, RootPorts ports, RootPorts udpPorts, Catalogue.Recipe recipe, int mode,
               String iface, String count, String bytes, String selinux, String error, String quic, String discord,
               WebTarget websiteTarget) {
            this.phase = phase;
            this.ports = ports;
            this.udpPorts = udpPorts;
            this.recipe = recipe;
            this.mode = mode;
            this.iface = iface;
            this.count = count;
            this.bytes = bytes;
            this.selinux = selinux;
            this.error = error;
            this.quic = quic;
            this.discord = discord;
            this.websiteTarget = websiteTarget;
        }

        boolean usesUdp() {
            return !"OFF".equals(quic) || !"D0".equals(discord);
        }

        String appliedLabel() {
            return ProxyOptions.appliedLabel(recipe.id(), usesUdp(), quic, discord);
        }
    }

    private static volatile Status status = pending(IDLE, RootPorts.DEFAULT, RootPorts.DEFAULT, RootInterface.AUTO);

    private static Status pending(int phase, RootPorts ports, RootPorts udpPorts, int mode) {
        return new Status(phase, ports, udpPorts, null, mode, "-", "0", "0", "", "", "OFF", "D0", null);
    }

    static Status status() { return status; }

    static String snapshot() {
        Status value = status;
        try {
            return new JSONObject()
                    .put("running", value.phase == RUNNING)
                    .put("profile", value.recipe == null ? "" : value.recipe.id())
                    .put("interface", value.iface)
                    .put("nfqueue_outbound_packets", value.count)
                    .put("nfqueue_outbound_bytes", value.bytes)
                    .put("error", value.error).toString(2);
        } catch (JSONException e) {
            return "{}";
        }
    }

    static boolean busy() {
        return ModeSelection.rootClaimed();
    }

    static boolean canApply() {
        int phase = status.phase;
        return !busy() || phase == RUNNING || phase == WAITING || phase == FIREWALL_WAIT;
    }

    static boolean canStop() {
        return busy() && status.phase != ACTIVATING && status.phase != STOPPING
                && status.phase != ERROR && status.phase != ROOT_REQUIRED;
    }

    static boolean ordinaryActive() {
        return PacketBridge.hasActiveWorker() || PacketBridge.hasPendingCleanup() || EmbeddedAdb.busy()
                || ProxyService.hasRunRequest() || ProxyService.running || TcpStrategyScan.ordinaryBusy();
    }

    static boolean requestActivation(Context context, RootPorts ports, RootPorts udpPorts, int mode) {
        if (busy() || ModeSelection.rootActivated()) return false;
        return request(context, ACTIVATE, ports, udpPorts, mode, "", "OFF", "D0");
    }

    static boolean requestStart(Context context, String profile, RootPorts ports, RootPorts udpPorts,
                                int mode, String quic, String discord) {
        if (!ModeSelection.rootActivated() || !canApply() || TcpStrategyScan.busy()) return false;
        return request(context, START, ports, udpPorts, mode, profile, quic, discord);
    }

    static boolean requestWebsiteScan(Context context, WebTarget target, int[] numbers, int parallel) {
        if (!ModeSelection.rootActivated() || !canApply() || TcpStrategyScan.busy() || ordinaryActive()) return false;
        context.startForegroundService(new Intent(context, RootPacketService.class).setAction(SCAN)
                .putExtra("target", target.key).putExtra("strategies", numbers).putExtra("parallel", parallel));
        return true;
    }

    static void cancelWebsiteScan(Context context, WebTarget target) {
        context.startService(new Intent(context, RootPacketService.class).setAction(SCAN_STOP)
                .putExtra("target", target.key));
    }

    private static boolean request(Context context, String action, RootPorts ports, RootPorts udpPorts, int mode,
                                   String profile, String quic, String discord) {
        boolean claimed = busy();
        if (!ModeSelection.claimRoot(context, RootPacketService::ordinaryActive)) return false;
        try {
            context.startForegroundService(new Intent(context, RootPacketService.class).setAction(action)
                    .putExtra(PORTS, ports.toString()).putExtra(UDP_PORTS, udpPorts.toString())
                    .putExtra(PROFILE, profile).putExtra(MODE, mode)
                    .putExtra(QUIC, quic).putExtra(DISCORD, discord));
        } catch (RuntimeException e) {
            if (!claimed) ModeSelection.releaseRoot();
            throw e;
        }
        if (!claimed) status = pending(ACTIVATE.equals(action) ? ACTIVATING : CHECKING, ports, udpPorts, mode);
        ServiceRestoration.optionsChanged(context);
        return true;
    }

    static void requestDeactivation(Context context) {
        if (busy()) {
            if (canStop()) context.startService(new Intent(context, RootPacketService.class).setAction(DEACTIVATE));
        } else {
            ModeSelection.setRootActivated(false);
            status = pending(IDLE, status.ports, status.udpPorts, status.mode);
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::requestInterface;
    private final Runnable deadline = this::timedOut;
    private NotificationManager notifications;
    private ConnectivityManager connectivity;
    private RootSession session;
    private Request replacement, timeoutRecovery;
    private WebsiteRun websiteRun;
    private RootPorts ports = RootPorts.DEFAULT, udpPorts = RootPorts.DEFAULT;
    private Catalogue.Recipe recipe;
    private int mode;
    private boolean rootConfirmed, interfaceRequested, ready, cleaned, probePassed, deactivate;
    private boolean controlResponded, controlRetried, recoveryUsed;
    private long requestSentAt, lastReplyAt, controlDeadlineAt, interfaceLookupMs;
    private String requestedIface = "-";
    private String quic = "OFF", discord = "D0";
    private String selinux = "", error = "";
    private String lastCounterSample = "", loggedCounterSample = "";
    private long nextCounterLogAt;
    private RootAppSelection apps = RootAppSelection.SYSTEM;
    private Map<String, Integer> activeAppUids = Collections.emptyMap();
    private final BroadcastReceiver packagesChanged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (session == null || !apps.enabled || closing() || intent.getData() == null) return;
            String name = intent.getData().getSchemeSpecificPart();
            int uid = intent.getIntExtra(Intent.EXTRA_UID, -1);
            if (!apps.packages.contains(name) && !activeAppUids.containsValue(uid)) return;
            if (activeAppUids.equals(apps.resolve(getPackageManager()))) return;
            // Stop before continuing to use a UID whose package ownership has changed.
            replacement = null;
            timeoutRecovery = null;
            error = "APP_SELECTION_CHANGED";
            stopSession(STOPPING);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        connectivity = getSystemService(ConnectivityManager.class);
        notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL,
                language("Системный режим (Root)", "System mode (Root)"), NotificationManager.IMPORTANCE_LOW));
        IntentFilter packages = new IntentFilter(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(packagesChanged, packages, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(packagesChanged, packages);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? "" : intent.getAction();
        if (SCAN.equals(action)) {
            startForeground(NOTIFICATION, notification());
            WebTarget target = WebTarget.fromKey(intent.getStringExtra("target"));
            int[] numbers = intent.getIntArrayExtra("strategies");
            int parallel = intent.getIntExtra("parallel", 3);
            if (target != null && numbers != null && numbers.length != 0
                    && parallel >= 1 && parallel <= TcpStrategyScan.MAX_PARALLEL) {
                startWebsiteRun(target, numbers, parallel);
            }
            if (websiteRun == null && session == null) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelfResult(startId);
            }
            return START_NOT_STICKY;
        }
        if (SCAN_STOP.equals(action)) {
            if (websiteRun != null && websiteRun.scan.target.key.equals(intent.getStringExtra("target"))) {
                websiteRun.scan.cancel();
            }
            return START_NOT_STICKY;
        }
        if (STOP.equals(action) || DEACTIVATE.equals(action)) {
            if (DEACTIVATE.equals(action)) deactivate = true;
            timeoutRecovery = null;
            if (websiteRun != null) {
                websiteRun.stopRoot = true;
                websiteRun.scan.cancel();
                update(STOPPING, status.iface, status.count);
                return START_NOT_STICKY;
            }
            replacement = null;
            if (session != null && status.phase != STOPPING) {
                if (status.phase == APPLYING) update(STOPPING, status.iface, status.count);
                else stopSession(STOPPING);
            }
            return START_NOT_STICKY;
        }
        boolean activation = ACTIVATE.equals(action);
        if (!activation && !START.equals(action)) return START_NOT_STICKY;
        startForeground(NOTIFICATION, notification());
        if (websiteRun != null) return START_NOT_STICKY;
        if (!busy() || ordinaryActive()) {
            if (session == null) finish("SOCKS_ACTIVE", true);
            return START_NOT_STICKY;
        }
        if (status.phase == ERROR && session == null) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelfResult(startId);
            return START_NOT_STICKY;
        }
        if (closing()) return START_NOT_STICKY;
        if (activation == ModeSelection.rootActivated()) {
            if (session == null) finish("", true);
            return START_NOT_STICKY;
        }

        Request request;
        try {
            int interfaceMode = intent.getIntExtra(MODE, RootInterface.AUTO);
            if (interfaceMode < RootInterface.AUTO || interfaceMode > RootInterface.MOBILE) {
                throw new IllegalArgumentException("Invalid Root interface mode");
            }
            String quicProfile = intent.getStringExtra(QUIC);
            String discordProfile = intent.getStringExtra(DISCORD);
            QuicProfiles.hash(quicProfile);
            DiscordProfiles.hash(discordProfile);
            Catalogue.Recipe nextRecipe = activation ? null : Catalogue.load(this).get(intent.getStringExtra(PROFILE));
            String udpRange = intent.getStringExtra(UDP_PORTS);
            request = new Request(RootPorts.parse(intent.getStringExtra(PORTS)),
                    udpRange == null ? RootPorts.DEFAULT : RootPorts.parse(udpRange),
                    nextRecipe, interfaceMode, quicProfile, discordProfile,
                    activation ? RootAppSelection.SYSTEM : RootAppSelection.read(this));
        } catch (IOException | JSONException | IllegalArgumentException e) {
            AppLog.error("Root configuration", e);
            if (session == null) finish("CONFIG", true);
            return START_NOT_STICKY;
        }
        if (session == null) {
            startSession(request);
        } else if (canApply() && (recipe.number != request.recipe.number || mode != request.mode
                || ports.first != request.ports.first || ports.last != request.ports.last
                || udpPorts.first != request.udpPorts.first || udpPorts.last != request.udpPorts.last
                || !quic.equals(request.quic) || !discord.equals(request.discord)
                || apps.enabled != request.apps.enabled || !apps.packages.equals(request.apps.packages))) {
            replacement = request;
            stopSession(APPLYING);
        }
        return START_NOT_STICKY;
    }

    private void startWebsiteRun(WebTarget target, int[] numbers, int parallel) {
        if (!ModeSelection.rootActivated() || !canApply() || TcpStrategyScan.busy()) return;
        boolean claimed = busy();
        if (!ModeSelection.claimRoot(this, RootPacketService::ordinaryActive)) return;
        TcpStrategyScan scan = TcpStrategyScan.forTarget(target);
        if (!scan.reserve(true)) {
            if (!claimed) ModeSelection.releaseRoot();
            return;
        }
        int interfaceMode = RootActivity.settings(this).getInt("mode", RootInterface.AUTO);
        if (interfaceMode < RootInterface.AUTO || interfaceMode > RootInterface.MOBILE) interfaceMode = RootInterface.AUTO;
        Request previous = session == null ? null : currentRequest();
        RootWebsiteTransport transport = new RootWebsiteTransport(getApplicationContext(), main, connectivity,
                target, interfaceMode, scan::cancelledByUser);
        WebsiteRun run = new WebsiteRun(scan, numbers, parallel, previous, transport);
        websiteRun = run;
        notifications.notify(NOTIFICATION, notification());
        AppLog.line("ROOT_SCAN", "Start; target=" + target.key + "; strategies=" + numbers.length
                + "; parallel=" + parallel);
        if (session == null) launchWebsiteRun(run);
        else stopSession(APPLYING);
    }

    private Request currentRequest() {
        return new Request(ports, udpPorts, recipe, mode, quic, discord, apps);
    }

    private void launchWebsiteRun(WebsiteRun run) {
        if (!run.stopRoot) update(CHECKING, "-", "0");
        new Thread(() -> {
            try {
                run.scan.runDirect(run.numbers, run.parallel, run.transport, run.transport::probe);
            } finally {
                main.post(() -> {
                    boolean safe = run.transport.cleanupConfirmed();
                    finishWebsiteRun(run, safe ? "" : "CLEANUP", safe);
                });
            }
        }, "igareck-root-website").start();
    }

    private void finishWebsiteRun(WebsiteRun run, String failure, boolean safe) {
        if (websiteRun != run) return;
        websiteRun = null;
        run.scan.release();
        boolean resume = safe && failure.isEmpty() && !run.stopRoot && run.previous != null;
        AppLog.line("ROOT_SCAN", "End; target=" + run.scan.target.key + "; cleanup_confirmed=" + safe
                + "; resume_previous=" + resume);
        if (resume) startSession(run.previous);
        else finish(failure, safe);
    }

    private static final class WebsiteRun {
        final TcpStrategyScan scan;
        final int[] numbers;
        final int parallel;
        final Request previous;
        final RootWebsiteTransport transport;
        boolean stopRoot;

        WebsiteRun(TcpStrategyScan scan, int[] numbers, int parallel, Request previous, RootWebsiteTransport transport) {
            this.scan = scan;
            this.numbers = numbers;
            this.parallel = parallel;
            this.previous = previous;
            this.transport = transport;
        }
    }

    private void startSession(Request request) {
        startSession(request, false);
    }

    private void startSession(Request request, boolean recovering) {
        mode = request.mode;
        ports = request.ports;
        udpPorts = request.udpPorts;
        recipe = request.recipe;
        quic = request.quic;
        discord = request.discord;
        rootConfirmed = interfaceRequested = ready = cleaned = probePassed = deactivate = false;
        controlResponded = controlRetried = false;
        recoveryUsed = recovering;
        requestSentAt = lastReplyAt = controlDeadlineAt = interfaceLookupMs = 0;
        requestedIface = "-";
        selinux = error = "";
        lastCounterSample = loggedCounterSample = "";
        nextCounterLogAt = 0;
        apps = request.apps;
        activeAppUids = apps.resolve(getPackageManager());
        if (apps.enabled && activeAppUids.isEmpty()) {
            finish("APP_SELECTION_EMPTY", true);
            return;
        }
        StringBuilder uids = new StringBuilder();
        for (int uid : new TreeSet<>(activeAppUids.values())) {
            if (uids.length() != 0) uids.append(',');
            uids.append(uid);
        }
        update(recipe == null ? ACTIVATING : CHECKING, "-", "0");
        notifications.notify(NOTIFICATION, notification());
        session = new RootSession(getApplicationContext(), ports, udpPorts, recipe, quic, discord, main, this,
                uids.toString());
        session.start();
        main.postDelayed(deadline, 30_000);
    }

    private static boolean closing() {
        return status.phase == STOPPING || status.phase == APPLYING;
    }

    @Override public void line(RootSession sender, String message) {
        if (sender != session) return;
        if (message.matches("ROOT (Enforcing|Permissive|Disabled|Unknown)")) {
            rootConfirmed = true;
            selinux = message.substring(5);
            if (recipe != null) {
                AppLog.line("ROOT_NFQUEUE", "uid=0; SELinux=" + selinux + "; profile=" + recipe.id()
                        + "; recipe_sha256=" + recipe.hash + "; ports=" + ports
                        + "; udp_ports=" + udpPorts + "; quic=" + quic + "; discord=" + discord
                        + "; avd_compat=" + sender.usesAvdCompatibleTcp()
                        + (apps.enabled ? "; selected_apps=" + activeAppUids.size() : ""));
                if (!closing()) requestInterface();
            }
        } else if ("PROBE_OK".equals(message) && recipe == null) {
            probePassed = true;
        } else if (message.matches("READY [0-9]+ [0-9]+")) {
            ready = true;
            AppLog.line("ROOT_NFQUEUE", "Queue and engine PID: " + message.substring(6));
        } else if (message.matches("STATE (-|[A-Za-z0-9][A-Za-z0-9_.-]{0,14}) [0-9]{1,20} [0-9]{1,20}")) {
            if (closing()) return;
            String[] fields = message.split(" ");
            String iface = fields[1];
            boolean interfaceChanged = !iface.equals(status.iface);
            if (interfaceChanged) AppLog.line("ROOT_NFQUEUE", "Interface=" + iface + "; ports=" + ports);
            if (!iface.equals("-")) {
                lastCounterSample = "Counters; profile=" + recipe.id() + "; interface=" + iface
                        + "; outbound_packets=" + fields[2] + "; outbound_bytes=" + fields[3];
                boolean firstPackets = status.count.equals("0") && !fields[2].equals("0");
                if (interfaceChanged || firstPackets || SystemClock.elapsedRealtime() >= nextCounterLogAt) {
                    logCounters();
                }
            }
            update(iface.equals("-") ? WAITING : RUNNING, iface, fields[2], fields[3]);
            pollAgain();
        } else if (message.equals("FIREWALL_BUSY INTERFACE") || message.equals("FIREWALL_BUSY COUNTERS")) {
            if (closing()) return;
            AppLog.line("ROOT_NFQUEUE", message);
            update(FIREWALL_WAIT, status.iface, status.count);
            pollAgain();
        } else if (message.matches("ERROR [A-Z_]+")) {
            error = message.substring(6);
            AppLog.line("ROOT_NFQUEUE", error);
        } else if (message.equals("CLEAN")) {
            cleaned = true;
        } else if (!message.isEmpty()) {
            AppLog.line("ROOT_NFQUEUE", message);
        }
    }

    @Override public void exited(RootSession sender, String failure) {
        if (sender != session) return;
        logCounters();
        if (recipe == null && probePassed && rootConfirmed && !closing() && error.isEmpty() && failure.isEmpty()) {
            ModeSelection.setRootActivated(true);
            AppLog.line("ROOT_NFQUEUE", "Root activated; uid=0; SELinux=" + selinux + "; strategy idle");
            finish("", true);
            return;
        }
        boolean safe = cleaned || !interfaceRequested;
        if (!safe) {
            error = "CLEANUP";
        } else if (error.isEmpty()) {
            if (closing() && (cleaned || failure.isEmpty())) failure = "";
            else if (!rootConfirmed && failure.equals("SESSION_EXIT")) failure = "SU_DENIED";
            else if (failure.isEmpty()) failure = "SESSION_EXIT";
            error = failure;
        }
        Request next = replacement;
        replacement = null;
        Request recovery = timeoutRecovery;
        timeoutRecovery = null;
        main.removeCallbacks(deadline);
        main.removeCallbacks(poll);
        WebsiteRun run = websiteRun;
        if (run != null) {
            session = null;
            if (safe && error.isEmpty()) launchWebsiteRun(run);
            else {
                run.scan.error = error;
                run.scan.finished = true;
                AppLog.line("ROOT_SCAN", "Could not stop the previous session; status=" + error);
                finishWebsiteRun(run, error, safe);
            }
        } else if (recovery != null && cleaned && "SESSION_TIMEOUT".equals(error) && !deactivate) {
            logControl("Restarting profile after confirmed cleanup; profile=" + recovery.recipe.id());
            startSession(recovery, true);
        } else if (next != null && safe && error.isEmpty()) {
            startSession(next);
        } else finish(error, safe);
    }

    private void logCounters() {
        if (lastCounterSample.equals(loggedCounterSample)) return;
        AppLog.line("ROOT_NFQUEUE", lastCounterSample);
        loggedCounterSample = lastCounterSample;
        nextCounterLogAt = SystemClock.elapsedRealtime() + COUNTER_LOG_INTERVAL_MS;
    }

    private void requestInterface() {
        if (session == null || closing()) return;
        try {
            long selectingAt = SystemClock.elapsedRealtime();
            requestedIface = RootInterface.select(connectivity, mode);
            interfaceRequested = true;
            requestSentAt = SystemClock.elapsedRealtime();
            interfaceLookupMs = requestSentAt - selectingAt;
            if (!session.use(requestedIface)) throw new IllegalStateException("Control pipe");
        } catch (RuntimeException e) {
            AppLog.error("Root interface", e);
            error = "SESSION_EXIT";
            stopSession(STOPPING);
            return;
        }
        long wait = controlRetried ? CONTROL_RETRY_MS : ready ? CONTROL_TIMEOUT_MS : 20_000;
        controlDeadlineAt = SystemClock.elapsedRealtime() + wait;
        main.removeCallbacks(deadline);
        main.postDelayed(deadline, wait);
    }

    private void pollAgain() {
        if (controlRetried) {
            logControl("Control response recovered after retry; " + controlDetail());
            controlRetried = false;
        }
        if (!controlResponded && recoveryUsed) logControl("Restarted control session is responding");
        controlResponded = true;
        lastReplyAt = SystemClock.elapsedRealtime();
        main.removeCallbacks(deadline);
        main.removeCallbacks(poll);
        main.postDelayed(poll, 2_000);
    }

    private void stopSession(int phase) {
        update(phase, status.iface, status.count);
        main.removeCallbacks(poll);
        main.removeCallbacks(deadline);
        session.close();
        main.postDelayed(deadline, 20_000);
    }

    private void timedOut() {
        if (session == null) return;
        if (closing()) {
            if (error.isEmpty()) error = ready ? "CLEANUP" : "SU_TIMEOUT";
            replacement = null;
            timeoutRecovery = null;
            update(STOPPING, status.iface, status.count);
            session.abort();
        } else if (controlResponded && !controlRetried && error.isEmpty()) {
            // A delayed reply after suspend is recoverable. Keep the rules while checking again.
            controlRetried = true;
            logControl("Control response delayed; retrying; " + controlDetail());
            requestInterface();
        } else {
            if (error.isEmpty()) error = rootConfirmed ? "SESSION_TIMEOUT" : "SU_TIMEOUT";
            if ("SESSION_TIMEOUT".equals(error) && controlResponded && !recoveryUsed && recipe != null) {
                timeoutRecovery = currentRequest();
            }
            logControl("Control deadline expired; status=" + error
                    + "; recovery_requested=" + (timeoutRecovery != null) + "; " + controlDetail());
            stopSession(STOPPING);
        }
    }

    private String controlDetail() {
        long now = SystemClock.elapsedRealtime();
        return "interface=" + requestedIface + "; wait_ms=" + (requestSentAt == 0 ? -1 : now - requestSentAt)
                + "; last_reply_age_ms=" + (lastReplyAt == 0 ? -1 : now - lastReplyAt)
                + "; overdue_ms=" + (controlDeadlineAt == 0 ? -1 : Math.max(0, now - controlDeadlineAt))
                + "; interface_lookup_ms=" + interfaceLookupMs;
    }

    private static void logControl(String message) {
        AppLog.line("ROOT_NFQUEUE", message);
        Log.i("IgareckRoot", message);
    }

    private void finish(String failure, boolean safe) {
        main.removeCallbacks(poll);
        main.removeCallbacks(deadline);
        session = null;
        error = failure;
        boolean missingSu = RootAccess.SU_MISSING.equals(failure);
        update(failure.isEmpty() ? IDLE : missingSu ? ROOT_REQUIRED : ERROR, "-", "0");
        if (safe) {
            if (deactivate || missingSu || "SU_REQUIRED".equals(failure) || "SU_DENIED".equals(failure)
                    || "SU_UNAVAILABLE".equals(failure)) ModeSelection.setRootActivated(false);
            ModeSelection.releaseRoot();
        }
        if (recipe != null || !failure.isEmpty()) {
            AppLog.line("ROOT_NFQUEUE", failure.isEmpty() ? "Stopped; own rules removed" : "Stop status=" + failure);
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void update(int phase, String iface, String count) {
        update(phase, iface, count, iface.equals("-") ? "0" : status.bytes);
    }

    private void update(int phase, String iface, String count, String bytes) {
        Status previous = status;
        WebTarget target = websiteRun != null && (phase == CHECKING || phase == APPLYING)
                ? websiteRun.scan.target : null;
        status = new Status(phase, ports, udpPorts, recipe, mode, iface, count, bytes, selinux, error, quic, discord, target);
        if (phase != CHECKING && busy() && (phase != previous.phase || !iface.equals(previous.iface))) {
            notifications.notify(NOTIFICATION, notification());
        }
    }

    private Notification notification() {
        int immutable = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent open = PendingIntent.getActivity(this, NOTIFICATION,
                new Intent(this, RootActivity.class), immutable);
        PendingIntent stop = PendingIntent.getService(this, NOTIFICATION,
                new Intent(this, RootPacketService.class).setAction(STOP), immutable);
        String detail = websiteRun != null ? language("Проверка TCP-стратегий", "TCP strategy check") + " · " + websiteRun.scan.target.label
                : status.phase == RUNNING ? status.iface + " · " + status.appliedLabel() + " · IPv4/TCP " + status.ports
                : RootActivity.phase(this, status);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle(language("Igareck AntiDPI · Root", "Igareck AntiDPI · Root"))
                .setContentText(detail).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,
                        language("Остановить", "Stop"), stop).build())
                .build();
    }

    private String language(String ru, String en) { return UiLanguage.choose(this, ru, en); }

    @Override public void onDestroy() {
        unregisterReceiver(packagesChanged);
        main.removeCallbacks(poll);
        main.removeCallbacks(deadline);
        replacement = null;
        timeoutRecovery = null;
        if (websiteRun != null) {
            websiteRun.stopRoot = true;
            websiteRun.scan.cancel();
        }
        if (session != null) {
            update(STOPPING, status.iface, status.count);
            session.close();
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
