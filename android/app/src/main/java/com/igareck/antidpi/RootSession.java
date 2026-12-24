/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Handler;
import android.os.Process;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/** A single su session. The embedded script owns the engine and every firewall change. */
final class RootSession {
    interface Callbacks {
        void line(RootSession session, String text);
        void exited(RootSession session, String error);
    }

    static final class ScanPorts {
        final int slot, first, last;

        ScanPorts(int slot, int first, int last) {
            this.slot = slot;
            this.first = first;
            this.last = last;
        }
    }

    private final Context context;
    private final RootPorts ports, udpPorts;
    private final Catalogue.Recipe recipe;
    private final String quic, discord;
    private final Handler handler;
    private final Callbacks callbacks;
    private final ScanPorts scanPorts;
    private final String appUids;
    private java.lang.Process process;
    private boolean closed;
    private boolean abort;

    RootSession(Context context, RootPorts ports, RootPorts udpPorts, Catalogue.Recipe recipe,
                String quic, String discord, Handler handler, Callbacks callbacks, String appUids) {
        this(context, ports, udpPorts, recipe, quic, discord, handler, callbacks, null, appUids);
    }

    RootSession(Context context, RootPorts ports, RootPorts udpPorts, Catalogue.Recipe recipe,
                String quic, String discord, Handler handler, Callbacks callbacks, ScanPorts scanPorts) {
        this(context, ports, udpPorts, recipe, quic, discord, handler, callbacks, scanPorts, "");
    }

    private RootSession(Context context, RootPorts ports, RootPorts udpPorts, Catalogue.Recipe recipe,
                        String quic, String discord, Handler handler, Callbacks callbacks,
                        ScanPorts scanPorts, String appUids) {
        this.context = context;
        this.ports = ports;
        this.udpPorts = udpPorts;
        this.recipe = recipe;
        this.quic = quic;
        this.discord = discord;
        this.handler = handler;
        this.callbacks = callbacks;
        this.scanPorts = scanPorts;
        this.appUids = appUids;
    }

    void start() {
        new Thread(this::run, "igareck-root-session").start();
    }

    private void run() {
        String error = "";
        try {
            String command = command(script(), context.getApplicationInfo(), Process.myUid(), ports, udpPorts, recipe,
                    quic, discord, usesAvdCompatibleTcp(), scanPorts, appUids);
            java.lang.Process child;
            try {
                child = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
            } catch (IOException e) {
                AppLog.error("Root session", e);
                error = RootAccess.launchFailure(context, e);
                return;
            }
            synchronized (this) {
                process = child;
                if (closed) closePipe(child);
                if (abort) child.destroy();
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(child.getInputStream(),
                    StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null; ) {
                    String event = line.length() > 400 ? line.substring(0, 400) : line;
                    handler.post(() -> callbacks.line(this, event));
                }
            }
            if (child.waitFor() != 0) error = "SESSION_EXIT";
        } catch (IOException e) {
            AppLog.error("Root session", e);
            error = "SU_UNAVAILABLE";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error = "SESSION_EXIT";
        } finally {
            close();
            String result = error;
            handler.post(() -> callbacks.exited(this, result));
        }
    }

    synchronized boolean use(String iface) {
        return !closed && write("USE " + iface + "\n");
    }

    synchronized void close() {
        if (closed) return;
        closed = true;
        if (process != null) closePipe(process);
    }

    synchronized void abort() {
        abort = true;
        close();
        if (process != null) process.destroy();
    }

    private boolean write(String command) {
        if (process == null) return false;
        try {
            process.getOutputStream().write(command.getBytes(StandardCharsets.UTF_8));
            process.getOutputStream().flush();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static void closePipe(java.lang.Process child) {
        try {
            child.getOutputStream().close();
        } catch (IOException ignored) {}
    }

    private String script() throws IOException {
        try (InputStream input = context.getAssets().open("root/session.sh");
                ByteArrayOutputStream result = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int count; (count = input.read(buffer)) != -1; ) result.write(buffer, 0, count);
            return new String(result.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    boolean usesAvdCompatibleTcp() {
        return PacketCommand.usesAvdCompatibleTcp(recipe);
    }

    static String command(String script, ApplicationInfo app, int owner, RootPorts ports, RootPorts udpPorts,
                          Catalogue.Recipe recipe, String quic, String discord, boolean compatibleTcp) throws IOException {
        return command(script, app, owner, ports, udpPorts, recipe, quic, discord, compatibleTcp, null, "");
    }

    private static String command(String script, ApplicationInfo app, int owner, RootPorts ports, RootPorts udpPorts,
                                  Catalogue.Recipe recipe, String quic, String discord, boolean compatibleTcp,
                                  ScanPorts scanPorts, String appUids) throws IOException {
        String engine = Paths.get(app.nativeLibraryDir, "libnfqws2_root.so").toString();
        String operation = recipe == null ? "probe" : scanPorts != null ? "scan" : appUids.isEmpty() ? "run" : "scoped";
        StringBuilder command = new StringBuilder("exec /system/bin/sh -c ").append(quote(script))
                .append(" igareck-nfq ").append(operation).append(' ')
                .append(quote(app.sourceDir)).append(' ').append(quote(engine)).append(' ').append(owner);
        if (recipe == null) return command.toString();
        if (scanPorts != null) {
            command.append(' ').append(scanPorts.slot).append(' ').append(scanPorts.first)
                    .append(' ').append(scanPorts.last);
        } else if (!appUids.isEmpty()) {
            int mark = 0x49000000 | ThreadLocalRandom.current().nextInt(1 << 24);
            command.append(' ').append(quote(appUids)).append(' ')
                    .append(String.format(Locale.ROOT, "0x%08x", mark));
        }
        boolean datagrams = !"OFF".equals(quic) || !"D0".equals(discord);
        command.append(' ').append(ports.first).append(' ').append(ports.last)
                .append(' ').append(udpPorts.first).append(' ').append(udpPorts.last)
                .append(recipe.needsGuard && !compatibleTcp ? " 1" : " 0")
                .append(datagrams ? " 1" : " 0");
        if (!compatibleTcp && recipe.init != null) command.append(' ').append(quote("--lua-init=" + recipe.init));
        List<String> filters = new ArrayList<>(PacketCommand.tcpArgs(recipe, compatibleTcp));
        PacketCommand.appendUdpFilters(filters, quic, discord, udpPorts.engineRange());
        for (String option : filters) command.append(' ').append(quote(option));
        return command.toString();
    }

    private static String quote(String value) {
        return "'" + value.replace("'", "'\"'\"'") + "'";
    }
}
