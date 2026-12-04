package org.vcell.restq.limits;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;

import com.google.common.net.InetAddresses;

/**
 * The address of the client behind a request, and the key the anonymous limiter counts it under
 * (docs/api-v2-anonymous-limits-design.md §3.1, §3.2, D20-3).
 *
 * <p>The address is the {@code X-Real-IP} header that ingress-nginx sets to the TCP peer, overwriting any value the
 * client sent; vcell-rest is reachable from outside only through the ingress, so the header is trusted without a proxy
 * list. Without the header (tests, local runs), or with a value that is not an IP address literal, it is the peer
 * address. The header is parsed as a literal only: a host name is never looked up.
 *
 * <p>The key is the address itself for IPv4, and the {@code /64} prefix for IPv6, since one host commonly holds a whole
 * {@code /64}. An IPv4-mapped IPv6 address is keyed as its IPv4 address.
 *
 * @param ip  the client's address, as logged ({@code client.ip})
 * @param key what the limiter counts the address under
 */
public record ClientAddress(String ip, String key) {

    /** The client address of a request: {@code headerValue} if it is an IP literal, otherwise {@code peer}. */
    public static ClientAddress of(String headerValue, String peer) {
        ClientAddress fromHeader = parse(headerValue);
        if (fromHeader != null) {
            return fromHeader;
        }
        ClientAddress fromPeer = parse(peer);
        if (fromPeer != null) {
            return fromPeer;
        }
        // not an IP literal (a Unix socket, or nothing): one shared key, never a host name lookup
        return new ClientAddress("unknown", "unknown");
    }

    /** The address and key of an IP literal (brackets allowed for IPv6), or null if it is not one. */
    static ClientAddress parse(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        if (v.startsWith("[") && v.endsWith("]")) {
            v = v.substring(1, v.length() - 1);
        }
        if (v.isEmpty() || !InetAddresses.isInetAddress(v)) {
            return null;
        }
        InetAddress address = InetAddresses.forString(v);
        if (address instanceof Inet4Address) {
            String ip = address.getHostAddress();
            return new ClientAddress(ip, ip);
        }
        if (address instanceof Inet6Address) {
            byte[] bytes = address.getAddress();
            if (isIpv4Mapped(bytes)) {
                String ip = (bytes[12] & 0xff) + "." + (bytes[13] & 0xff) + "." + (bytes[14] & 0xff) + "." + (bytes[15] & 0xff);
                return new ClientAddress(ip, ip);
            }
            byte[] prefix = new byte[16];
            System.arraycopy(bytes, 0, prefix, 0, 8);
            String key = InetAddresses.toAddrString(prefixAddress(prefix)) + "/64";
            return new ClientAddress(InetAddresses.toAddrString(address), key);
        }
        return null;
    }

    private static boolean isIpv4Mapped(byte[] b) {
        if (b.length != 16) {
            return false;
        }
        for (int i = 0; i < 10; i++) {
            if (b[i] != 0) {
                return false;
            }
        }
        return (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff;
    }

    private static InetAddress prefixAddress(byte[] sixteen) {
        try {
            return InetAddress.getByAddress(sixteen);   // an address from bytes: no lookup
        } catch (java.net.UnknownHostException e) {
            throw new IllegalArgumentException(e);      // only for a length other than 4 or 16
        }
    }
}
