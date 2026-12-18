package com.liuqitech.accountingassistant.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * 解析真实客户端 IP。仅当直连来源命中 TRUSTED_PROXIES 时，才解析
 * X-Forwarded-For / X-Real-IP；否则始终只信任直连对端地址。
 */
@Component
public class ClientIpResolver {

    public record Resolved(String remoteIp, String clientIp) {}

    private record IpAddress(byte[] bytes) {
        String canonical() {
            try {
                return InetAddress.getByAddress(bytes).getHostAddress();
            } catch (Exception e) {
                throw new IllegalStateException("无法格式化 IP 地址", e);
            }
        }
    }

    private record IpPrefix(byte[] network, int bits) {
        boolean contains(IpAddress address) {
            if (network.length != address.bytes().length) return false;
            int fullBytes = bits / 8;
            for (int i = 0; i < fullBytes; i++) {
                if (network[i] != address.bytes()[i]) return false;
            }
            int remainingBits = bits % 8;
            if (remainingBits > 0) {
                int mask = (0xFF << (8 - remainingBits)) & 0xFF;
                return (network[fullBytes] & mask) == (address.bytes()[fullBytes] & mask);
            }
            return true;
        }
    }

    private final List<IpPrefix> trustedProxies;

    public ClientIpResolver(@Value("${app.trusted-proxies:}") String configured) {
        this.trustedProxies = List.copyOf(parseTrustedProxies(configured));
    }

    public Resolved resolve(HttpServletRequest request) {
        HttpServletRequest raw = rawRequest(request);
        String rawRemote = raw.getRemoteAddr();
        IpAddress remote = parseIp(rawRemote);
        if (remote == null) {
            String fallback = sanitizeHeaderValue(rawRemote, 64);
            return new Resolved(fallback, fallback);
        }
        String remoteIp = remote.canonical();
        if (!isTrusted(remote)) {
            return new Resolved(remoteIp, remoteIp);
        }
        String forwarded = raw.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String[] parts = forwarded.split(",");
            for (int i = parts.length - 1; i >= 0; i--) {
                IpAddress address = parseIp(parts[i]);
                if (address != null && !isTrusted(address)) {
                    return new Resolved(remoteIp, address.canonical());
                }
            }
        }
        String realIp = raw.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            IpAddress address = parseIp(realIp);
            if (address != null) {
                return new Resolved(remoteIp, address.canonical());
            }
        }
        return new Resolved(remoteIp, remoteIp);
    }

    private boolean isTrusted(IpAddress address) {
        for (IpPrefix prefix : trustedProxies) {
            if (prefix.contains(address)) return true;
        }
        return false;
    }

    private static HttpServletRequest rawRequest(HttpServletRequest request) {
        HttpServletRequest current = request;
        for (int depth = 0; depth < 16 && current instanceof HttpServletRequestWrapper wrapper; depth++) {
            if (!(wrapper.getRequest() instanceof HttpServletRequest next) || next == current) break;
            current = next;
        }
        return current;
    }

    private static List<IpPrefix> parseTrustedProxies(String configured) {
        List<IpPrefix> prefixes = new ArrayList<>();
        if (configured == null) return prefixes;
        for (String raw : configured.split(",")) {
            String entry = raw.trim();
            if (entry.isEmpty()) continue;
            int slash = entry.indexOf('/');
            if (slash >= 0) {
                if (entry.indexOf('/', slash + 1) >= 0) throw invalidTrustedProxies();
                String addressRaw = entry.substring(0, slash);
                String prefixRaw = entry.substring(slash + 1);
                byte[] rawBytes = parseRawAddressBytes(addressRaw);
                if (rawBytes == null) throw invalidTrustedProxies();
                int prefixBits;
                try {
                    prefixBits = Integer.parseInt(prefixRaw);
                } catch (NumberFormatException e) {
                    throw invalidTrustedProxies();
                }
                if (prefixBits < 0 || prefixBits > rawBytes.length * 8) throw invalidTrustedProxies();
                byte[] normalized = normalizeMapped(rawBytes);
                if (rawBytes.length == 16 && normalized.length == 4) {
                    if (prefixBits >= 96) {
                        int bits = prefixBits - 96;
                        prefixes.add(new IpPrefix(mask(normalized, bits), bits));
                    } else {
                        prefixes.add(new IpPrefix(mask(rawBytes, prefixBits), prefixBits));
                    }
                } else {
                    prefixes.add(new IpPrefix(mask(rawBytes, prefixBits), prefixBits));
                }
            } else {
                byte[] rawBytes = parseRawAddressBytes(entry);
                if (rawBytes == null) throw invalidTrustedProxies();
                byte[] normalized = normalizeMapped(rawBytes);
                prefixes.add(new IpPrefix(normalized, normalized.length * 8));
            }
        }
        return prefixes;
    }

    private static byte[] parseRawAddressBytes(String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        if (value.isEmpty()) return null;
        if (value.startsWith("[")) {
            int end = value.indexOf(']');
            if (end < 0) return null;
            String rest = value.substring(end + 1);
            if (!rest.isEmpty() && !(rest.startsWith(":") && rest.substring(1).matches("\\d{1,5}"))) {
                return null;
            }
            value = value.substring(1, end);
        } else if (countChar(value, ':') == 1 && value.indexOf('.') >= 0) {
            int index = value.indexOf(':');
            String host = value.substring(0, index);
            String port = value.substring(index + 1);
            if (parseIpv4(host) != null && port.matches("\\d{1,5}")) {
                value = host;
            }
        }
        byte[] ipv4 = parseIpv4(value);
        if (ipv4 != null) return ipv4;
        if (value.indexOf(':') < 0 || !value.matches("[0-9a-fA-F:.]+")) return null;
        try {
            return InetAddress.getByName(value).getAddress();
        } catch (Exception e) {
            return null;
        }
    }

    private static IpAddress parseIp(String raw) {
        byte[] bytes = parseRawAddressBytes(raw);
        return bytes == null ? null : new IpAddress(normalizeMapped(bytes));
    }

    private static byte[] parseIpv4(String value) {
        if (value == null || !value.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return null;
        String[] parts = value.split("\\.");
        byte[] bytes = new byte[4];
        for (int i = 0; i < 4; i++) {
            int octet = Integer.parseInt(parts[i]);
            if (octet > 255) return null;
            bytes[i] = (byte) octet;
        }
        return bytes;
    }

    private static byte[] normalizeMapped(byte[] bytes) {
        if (bytes.length != 16) return bytes;
        for (int i = 0; i < 10; i++) {
            if (bytes[i] != 0) return bytes;
        }
        if (bytes[10] != (byte) 0xff || bytes[11] != (byte) 0xff) return bytes;
        byte[] ipv4 = new byte[4];
        System.arraycopy(bytes, 12, ipv4, 0, 4);
        return ipv4;
    }

    private static byte[] mask(byte[] bytes, int bits) {
        byte[] masked = bytes.clone();
        int fullBytes = bits / 8;
        int remainingBits = bits % 8;
        if (fullBytes < masked.length) {
            if (remainingBits > 0) {
                masked[fullBytes] = (byte) (masked[fullBytes] & (0xFF << (8 - remainingBits)));
                fullBytes++;
            }
            for (int i = fullBytes; i < masked.length; i++) masked[i] = 0;
        }
        return masked;
    }

    private static int countChar(String value, char target) {
        int count = 0;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) == target) count++;
        }
        return count;
    }

    private static IllegalArgumentException invalidTrustedProxies() {
        return new IllegalArgumentException("TRUSTED_PROXIES must contain valid IP addresses or CIDR ranges");
    }

    public static String sanitizeHeaderValue(String raw, int maxRunes) {
        if (raw == null) return "";
        String value = raw.strip();
        if (value.isEmpty()) return "";
        StringBuilder result = new StringBuilder();
        int count = 0;
        for (int i = 0; i < value.length(); ) {
            int codePoint = value.codePointAt(i);
            i += Character.charCount(codePoint);
            if (codePoint == '\r' || codePoint == '\n' || codePoint == '\t') {
                codePoint = ' ';
            } else if (Character.isISOControl(codePoint)) {
                continue;
            }
            if (maxRunes > 0 && count >= maxRunes) break;
            result.appendCodePoint(codePoint);
            count++;
        }
        return result.toString().strip();
    }

    public static String optional(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
