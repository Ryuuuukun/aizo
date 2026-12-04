package com.shouryuuko.aizo.ip;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.List;
import java.util.regex.Pattern;

record IpNetwork(byte[] address, int bits) {
    private static final Pattern IPV4 = Pattern.compile("(?:0|[1-9][0-9]{0,2})(?:\\.(?:0|[1-9][0-9]{0,2})){3}");
    private static final Pattern IPV6 = Pattern.compile("[0-9a-fA-F:.]{2,45}");
    private static final List<IpNetwork> PRIVATE = networks(
            "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12",
            "192.168.0.0/16", "::1/128", "fc00::/7", "fe80::/10", "fec0::/10");
    private static final List<IpNetwork> SPECIAL = networks(
            "0.0.0.0/8", "192.0.0.0/24", "192.0.2.0/24", "192.88.99.0/24", "198.18.0.0/15",
            "198.51.100.0/24", "203.0.113.0/24", "224.0.0.0/4", "240.0.0.0/4",
            "2001::/23", "2001:db8::/32", "2002::/16", "3ffe::/16", "3fff::/20", "5f00::/16");
    private static final IpNetwork IPV6_GLOBAL_UNICAST = parse("2000::/3");

    static InetAddress parseAddress(String address) {
        if (address.length() > 45
                || !(address.indexOf(':') >= 0 ? IPV6 : IPV4).matcher(address).matches()) {
            throw new IllegalArgumentException("Invalid address literal");
        }
        return InetAddress.ofLiteral(address);
    }

    static String scope(InetAddress address) {
        byte[] bytes = address.getAddress();
        if (PRIVATE.stream().anyMatch(network -> network.matches(bytes))) return "private";
        if (!(address instanceof Inet4Address) && !IPV6_GLOBAL_UNICAST.matches(bytes)) return "special";
        if (SPECIAL.stream().anyMatch(network -> network.matches(bytes))) return "special";
        return "public";
    }

    static IpNetwork parse(String cidr) {
        int separator = cidr.lastIndexOf('/');
        if (separator <= 0) throw new IllegalArgumentException("Invalid prefix");
        byte[] bytes = parseAddress(cidr.substring(0, separator)).getAddress();
        int bits = Integer.parseInt(cidr.substring(separator + 1));
        if (bits < 0 || bits > bytes.length * 8) throw new IllegalArgumentException("Invalid prefix length");
        return new IpNetwork(bytes, bits);
    }

    boolean matches(byte[] candidate) {
        if (address.length != candidate.length) return false;
        int completeBytes = bits / Byte.SIZE;
        for (int i = 0; i < completeBytes; i++) {
            if (address[i] != candidate[i]) return false;
        }
        int remaining = bits % Byte.SIZE;
        if (remaining == 0) return true;
        int mask = 0xff << (Byte.SIZE - remaining);
        return (address[completeBytes] & mask) == (candidate[completeBytes] & mask);
    }

    private static List<IpNetwork> networks(String... prefixes) {
        return java.util.Arrays.stream(prefixes).map(IpNetwork::parse).toList();
    }
}
