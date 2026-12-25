package dev.entrynav2.miniaa;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.Socket;

/** Pick the Wi-Fi or Ethernet network that reaches the head unit, and bind SSH sockets to it. */
final class CarNetwork {
    private CarNetwork() {}

    /** The active Wi-Fi or Ethernet network with the host on its subnet, or null. */
    static Network findOnLink(Context context, String host) {
        if (!host.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
            return null;
        }
        final InetAddress target;
        try {
            target = InetAddress.getByName(host);
        } catch (IOException e) {
            return null;
        }
        if (!(target instanceof Inet4Address)) {
            return null;
        }
        final ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        if (manager == null) {
            return null;
        }
        for (Network network : manager.getAllNetworks()) {
            final NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
            if (capabilities == null) {
                continue;
            }
            if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                continue;
            }
            final LinkProperties link = manager.getLinkProperties(network);
            if (link != null && onLink(link, target)) {
                return network;
            }
        }
        return null;
    }

    /** Wait for the phone to join the car's network after the Wi-Fi dialog, then return that network or null. */
    static Network awaitOnLink(Context context, String host, long timeoutMs) {
        final long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (true) {
            final Network network = findOnLink(context, host);
            if (network != null || timeoutMs <= 0 || System.nanoTime() >= deadline) {
                return network;
            }
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
    }

    static HeadUnit.Binder binder(final Network network) {
        if (network == null) {
            return null;
        }
        return new HeadUnit.Binder() {
            @Override
            public void bind(Socket socket) throws IOException {
                network.bindSocket(socket);
            }
        };
    }

    private static boolean onLink(LinkProperties link, InetAddress target) {
        final byte[] targetBytes = target.getAddress();
        if (targetBytes == null || targetBytes.length != 4) {
            return false;
        }
        for (LinkAddress address : link.getLinkAddresses()) {
            final InetAddress local = address.getAddress();
            if (local instanceof Inet4Address
                    && sameSubnet(local.getAddress(), address.getPrefixLength(), targetBytes)) {
                return true;
            }
        }
        return false;
    }

    /** True when the IPv4 target is in the subnet of the local address and prefix. */
    static boolean sameSubnet(byte[] local, int prefix, byte[] target) {
        if (local == null
                || target == null
                || local.length != 4
                || target.length != 4
                || prefix < 0
                || prefix > 32) {
            return false;
        }
        final long mask = prefix == 0 ? 0L : (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
        return (addressValue(local) & mask) == (addressValue(target) & mask);
    }

    private static long addressValue(byte[] bytes) {
        long value = 0;
        for (byte b : bytes) {
            value = (value << 8) | (b & 0xFFL);
        }
        return value;
    }
}
