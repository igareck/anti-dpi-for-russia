/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import java.net.Inet4Address;

final class RootInterface {
    static final int AUTO = 0, WIFI = 1, MOBILE = 2;
    static final String NONE = "-";

    static String select(ConnectivityManager connectivity, int mode) {
        Network active = connectivity.getActiveNetwork();
        NetworkCapabilities activeCaps = active == null ? null : connectivity.getNetworkCapabilities(active);
        String selected = NONE;
        int best = -1;
        for (Network network : connectivity.getAllNetworks()) {
            NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
            if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            int transport = transport(caps);
            if (transport < 0 || (mode == WIFI && transport != NetworkCapabilities.TRANSPORT_WIFI)
                    || (mode == MOBILE && transport != NetworkCapabilities.TRANSPORT_CELLULAR)) continue;
            LinkProperties link = connectivity.getLinkProperties(network);
            if (link == null || !ipv4Default(link)) continue;
            String name = link.getInterfaceName();
            if (name == null || !name.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,14}") || name.equals("lo")) continue;
            if (network.equals(active)) return name;

            int score = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? 10 : 0;
            if (activeCaps != null && activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    && activeCaps.hasTransport(transport)) score += 20;
            if (transport == NetworkCapabilities.TRANSPORT_WIFI) score += 2;
            else if (transport == NetworkCapabilities.TRANSPORT_CELLULAR) score += 1;
            if (score > best) {
                selected = name;
                best = score;
            }
        }
        return selected;
    }

    static Network forInterface(ConnectivityManager connectivity, String iface) {
        for (Network network : connectivity.getAllNetworks()) {
            NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
            LinkProperties link = connectivity.getLinkProperties(network);
            if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    && link != null && iface.equals(link.getInterfaceName()) && ipv4Default(link)) return network;
        }
        return null;
    }

    private static int transport(NetworkCapabilities caps) {
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return NetworkCapabilities.TRANSPORT_WIFI;
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return NetworkCapabilities.TRANSPORT_CELLULAR;
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return NetworkCapabilities.TRANSPORT_ETHERNET;
        return -1;
    }

    private static boolean ipv4Default(LinkProperties link) {
        for (RouteInfo route : link.getRoutes()) {
            if (route.isDefaultRoute() && route.getDestination().getAddress() instanceof Inet4Address) return true;
        }
        return false;
    }

    private RootInterface() {}
}
