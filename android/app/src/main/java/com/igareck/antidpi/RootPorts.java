/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

final class RootPorts {
    static final RootPorts DEFAULT = parse("all");

    final int first;
    final int last;

    private RootPorts(int first, int last) {
        this.first = first;
        this.last = last;
    }

    static RootPorts parse(String input) {
        if (input == null) throw new IllegalArgumentException("Missing ports");
        String value = input.trim().replace('–', '-').replace('—', '-');
        if ("all".equalsIgnoreCase(value) || "все".equalsIgnoreCase(value)) {
            return new RootPorts(1, 65535);
        }
        String[] ends = value.split("-", -1);
        if (ends.length > 2) throw new IllegalArgumentException("Invalid port range");
        int first = port(ends[0]);
        int last = ends.length == 1 ? first : port(ends[1]);
        if (first > last) throw new IllegalArgumentException("Reversed port range");
        return new RootPorts(first, last);
    }

    private static int port(String input) {
        String value = input.trim();
        if (!value.matches("[0-9]{1,5}")) throw new IllegalArgumentException("Invalid port");
        int port = Integer.parseInt(value);
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Port out of range");
        return port;
    }

    String engineRange() {
        if (first == last) return Integer.toString(first);
        return first + "-" + last;
    }

    @Override public String toString() {
        return first == 1 && last == 65535 ? "all" : engineRange();
    }
}
