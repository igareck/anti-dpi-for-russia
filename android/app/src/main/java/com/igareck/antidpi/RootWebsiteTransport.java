/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.Handler;
import android.os.ParcelFileDescriptor;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import org.json.JSONException;
import org.json.JSONObject;

/** Root transport for the shared website checker. A slot owns one queue and one port block. */
final class RootWebsiteTransport implements TcpStrategyScan.Transport {
    private static final int PORTS_PER_SLOT = 64;
    private final Context context;
    private final Handler main;
    private final ConnectivityManager connectivity;
    private final WebTarget target;
    private final int interfaceMode;
    private final BooleanSupplier cancelled;
    private final List<Slot> slots = new ArrayList<>();
    private volatile Map<Integer, Slot> active = Collections.emptyMap();
    private boolean cleanupConfirmed = true;

    RootWebsiteTransport(Context context, Handler main, ConnectivityManager connectivity,
                         WebTarget target, int interfaceMode, BooleanSupplier cancelled) {
        this.context = context;
        this.main = main;
        this.connectivity = connectivity;
        this.target = target;
        this.interfaceMode = interfaceMode;
        this.cancelled = cancelled;
    }

    @Override public JSONObject start(int[] numbers) throws Exception {
        if (!slots.isEmpty() || !cleanupConfirmed) throw new IOException("ROOT_SCAN_CLEANUP");
        String iface = RootInterface.select(connectivity, interfaceMode);
        Network network = RootInterface.forInterface(connectivity, iface);
        if (network == null) throw new IOException("ROOT_SCAN_NO_IPV4_INTERFACE");
        int[] ephemeral = ephemeralPorts();
        int first = 10_000;
        JSONObject ports = new JSONObject();
        Map<Integer, Slot> batch = new HashMap<>();
        Catalogue catalogue = Catalogue.load(context);
        for (int i = 0; i < numbers.length; i++) {
            String profile = "T" + numbers[i];
            Catalogue.Recipe recipe = catalogue.get(profile);
            PortBlock block = reserveBlock(first, ephemeral);
            Slot slot = new Slot(recipe, i + 1, block, iface, network);
            slots.add(slot);
            slot.session.start();
            await(slot.pending, 40, cancelled, "ROOT_SCAN_START_TIMEOUT");
            ports.put(profile, block.first);
            batch.put(block.first, slot);
            first = block.last + 1;
        }
        active = batch;
        return new JSONObject().put("youtube_ports", ports);
    }

    YoutubeProbe.Result probe(int firstPort, YoutubeProbe.Cancellation token, ScanDoh dns) throws IOException {
        Slot slot = active.get(firstPort);
        if (slot == null) throw new IOException("ROOT_SCAN_SLOT_UNAVAILABLE");
        Sample before = slot.sample(token);
        int[] localPort = {0};
        YoutubeProbe.Result result = YoutubeProbe.probeDirect(token, target, dns, () -> {
            Socket socket = slot.openSocket();
            localPort[0] = socket.getLocalPort();
            return socket;
        });
        if (token.stopped() || result.technical || localPort[0] == 0) return result;
        Sample after = slot.sample(token);
        // An HTTPS response only qualifies if this probe entered its assigned queue.
        boolean intercepted = Long.compareUnsigned(after.packets, before.packets) > 0
                && after.sequence != before.sequence;
        try {
            result.queueEvidence = new JSONObject().put("queue", slot.queue)
                    .put("local_port", localPort[0])
                    .put("packets_before", Long.toUnsignedString(before.packets))
                    .put("packets_after", Long.toUnsignedString(after.packets))
                    .put("bytes_after", Long.toUnsignedString(after.bytes))
                    .put("intercepted", intercepted);
        } catch (JSONException e) {
            throw new IOException("ROOT_SCAN_COUNTERS", e);
        }
        if (!intercepted) {
            result.pass = result.originReachable = false;
            result.technical = true;
            result.reason = "TRAFFIC_NOT_INTERCEPTED";
            result.error = slot.profile + " · NFQUEUE " + slot.queue + " · " + slot.iface;
            AppLog.line("ROOT_SCAN", result.reason + "; " + result.queueEvidence);
        }
        return result;
    }

    @Override public void stop() throws IOException {
        active = Collections.emptyMap();
        if (slots.isEmpty()) return;
        for (Slot slot : slots) slot.close();
        CompletableFuture<?>[] releases = slots.stream().map(s -> s.released).toArray(CompletableFuture<?>[]::new);
        CompletableFuture<Void> closed = CompletableFuture.allOf(releases);
        try {
            await(closed, 25, () -> false, "ROOT_SCAN_CLEANUP_TIMEOUT");
        } catch (IOException e) {
            for (Slot slot : slots) if (!slot.released.isDone()) slot.session.abort();
            try {
                await(closed, 3, () -> false, "ROOT_SCAN_CLEANUP_TIMEOUT");
            } catch (IOException timeout) {
                AppLog.error("Root scan cleanup", timeout);
            }
        }
        cleanupConfirmed = slots.stream().allMatch(s -> Boolean.TRUE.equals(s.released.getNow(false)));
        for (Slot slot : slots) slot.ports.close();
        slots.clear();
        if (!cleanupConfirmed) throw new IOException("ROOT_SCAN_CLEANUP");
    }

    boolean cleanupConfirmed() { return cleanupConfirmed; }

    private PortBlock reserveBlock(int candidate, int[] ephemeral) throws IOException {
        for (int first = candidate; first + PORTS_PER_SLOT <= 65_536; first += PORTS_PER_SLOT) {
            if (cancelled.getAsBoolean()) throw new IOException("ROOT_SCAN_CANCELLED");
            int last = first + PORTS_PER_SLOT - 1;
            if (last >= ephemeral[0] && first <= ephemeral[1]) continue;
            try {
                return new PortBlock(first, last);
            } catch (BindException inUse) {
                // A block may contain an existing socket or a connection in TIME_WAIT.
            }
        }
        throw new IOException("ROOT_SCAN_PORTS_UNAVAILABLE");
    }

    private static int[] ephemeralPorts() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/sys/net/ipv4/ip_local_port_range"))) {
            String range = reader.readLine();
            if (range != null) {
                String[] parts = range.trim().split("\\s+");
                if (parts.length == 2) {
                    int first = Integer.parseInt(parts[0]);
                    int last = Integer.parseInt(parts[1]);
                    if (first >= 1 && first <= last && last <= 65_535) return new int[]{first, last};
                }
            }
        } catch (IOException | NumberFormatException | SecurityException ignored) {}
        // This only guides the search. The bound sockets keep the chosen block exclusive.
        return new int[]{32_768, 60_999};
    }

    private static final class PortBlock {
        final int first, last;
        private final List<Socket> sockets = new ArrayList<>(PORTS_PER_SLOT);
        private final List<ParcelFileDescriptor> reservations = new ArrayList<>();
        private int next;

        PortBlock(int first, int last) throws IOException {
            this.first = first;
            this.last = last;
            try {
                for (int port = first; port <= last; port++) {
                    Socket socket = new Socket(Proxy.NO_PROXY);
                    sockets.add(socket);
                    socket.bind(new InetSocketAddress(port));
                }
            } catch (IOException | RuntimeException failure) {
                close();
                throw failure;
            }
        }

        Socket open(Network network) throws IOException {
            if (next == sockets.size()) throw new IOException("ROOT_SCAN_PORTS_UNAVAILABLE");
            Socket socket = sockets.get(next++);
            network.bindSocket(socket);
            // Retain the bound port through TLS close and until the scan rules are removed.
            ParcelFileDescriptor descriptor = ParcelFileDescriptor.fromSocket(socket);
            reservations.add(descriptor);
            if (Build.VERSION.SDK_INT < 29) reservations.add(descriptor.dup());
            return socket;
        }

        void close() {
            for (Socket socket : sockets) YoutubeProbe.close(socket);
            for (ParcelFileDescriptor descriptor : reservations) YoutubeProbe.close(descriptor);
        }
    }

    private static <T> T await(CompletableFuture<T> future, int seconds, BooleanSupplier stopped, String timeout)
            throws IOException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (!stopped.getAsBoolean()) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw new IOException(timeout);
            try {
                return future.get(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(100)), TimeUnit.NANOSECONDS);
            } catch (TimeoutException ignored) {
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("ROOT_SCAN_CANCELLED", e);
            } catch (ExecutionException e) {
                throw new IOException(e.getCause().getMessage(), e);
            }
        }
        throw new IOException("ROOT_SCAN_CANCELLED");
    }

    private static final class Sample {
        final long packets, bytes, sequence;

        Sample(String[] fields) {
            packets = Long.parseUnsignedLong(fields[2]);
            bytes = Long.parseUnsignedLong(fields[3]);
            sequence = Long.parseUnsignedLong(fields[4]);
        }
    }

    private final class Slot implements RootSession.Callbacks {
        final String profile, iface;
        final Network network;
        final PortBlock ports;
        final RootSession session;
        final CompletableFuture<Boolean> released = new CompletableFuture<>();
        private CompletableFuture<Sample> pending = new CompletableFuture<>();
        private boolean controlStarted, pipeFailed, closing, cleaned;
        private String failure = "";
        volatile int queue;

        Slot(Catalogue.Recipe recipe, int id, PortBlock ports, String iface, Network network) {
            this.profile = recipe.id();
            this.iface = iface;
            this.network = network;
            this.ports = ports;
            session = new RootSession(context, RootPorts.DEFAULT, RootPorts.DEFAULT, recipe,
                    "OFF", "D0", main, this, new RootSession.ScanPorts(id, ports.first, ports.last));
        }

        synchronized Socket openSocket() throws IOException {
            if (closing || released.isDone() || !failure.isEmpty()) {
                throw new IOException("ROOT_SCAN_SLOT_UNAVAILABLE · " + profile);
            }
            return ports.open(network);
        }

        Sample sample(YoutubeProbe.Cancellation token) throws IOException {
            CompletableFuture<Sample> request;
            synchronized (this) {
                if (closing || released.isDone() || !failure.isEmpty()) {
                    throw new IOException(failure.isEmpty() ? "ROOT_SCAN_ENGINE_EXIT · " + profile : failure);
                }
                pending = request = new CompletableFuture<>();
                send();
            }
            return await(request, 10, token::stopped, "ROOT_SCAN_COUNTER_TIMEOUT · " + profile);
        }

        private void send() {
            if (closing || pipeFailed) return;
            controlStarted = true;
            if (!session.use(iface)) {
                pipeFailed = true;
                // Drain the supervisor's final messages before reporting a pipe failure.
                session.close();
            }
        }

        synchronized void close() {
            closing = true;
            pending.completeExceptionally(new IOException("ROOT_SCAN_CANCELLED"));
            session.close();
        }

        @Override public synchronized void line(RootSession sender, String message) {
            if ("CLEAN".equals(message)) {
                cleaned = true;
            } else if (message.startsWith("ERROR ")) {
                fail(message.substring(6));
            } else if (!closing) {
                if ("SCAN_WAIT".equals(message)) {
                    send();
                } else if (message.matches("READY [0-9]{1,5} [0-9]+")) {
                    queue = Integer.parseInt(message.split(" ")[1]);
                    AppLog.line("ROOT_SCAN", "profile=" + profile + "; queue=" + queue
                            + "; local_ports=" + ports.first + "-" + ports.last + "; interface=" + iface
                            + "; avd_compat=" + sender.usesAvdCompatibleTcp());
                } else if (message.equals("FIREWALL_BUSY INTERFACE") || message.equals("FIREWALL_BUSY COUNTERS")) {
                    CompletableFuture<Sample> busyRequest = pending;
                    main.postDelayed(() -> {
                        synchronized (Slot.this) {
                            if (busyRequest == pending && !busyRequest.isDone()) send();
                        }
                    }, 200);
                } else if (message.startsWith("STATE ")) {
                    String[] fields = message.split(" ");
                    if (queue == 0 || fields.length != 5 || !iface.equals(fields[1])) {
                        fail("ROOT_SCAN_INTERFACE_OR_COUNTERS");
                    } else {
                        try {
                            pending.complete(new Sample(fields));
                        } catch (NumberFormatException e) {
                            fail("ROOT_SCAN_COUNTERS");
                        }
                    }
                } else if (!message.isEmpty()) {
                    AppLog.line("ROOT_SCAN", profile + "; " + message);
                }
            }
        }

        private void fail(String reason) {
            failure = reason + " · " + profile;
            pending.completeExceptionally(new IOException(failure));
            AppLog.line("ROOT_SCAN", failure);
        }

        @Override public synchronized void exited(RootSession sender, String error) {
            if (!closing && failure.isEmpty()) {
                if (pipeFailed) fail("ROOT_SCAN_CONTROL_PIPE");
                else fail(error.isEmpty() ? "ROOT_SCAN_ENGINE_EXIT" : error);
            }
            released.complete(cleaned || !controlStarted);
        }
    }
}
