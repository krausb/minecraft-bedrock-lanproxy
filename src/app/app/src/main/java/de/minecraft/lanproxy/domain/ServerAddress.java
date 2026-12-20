package de.minecraft.lanproxy.domain;

import java.net.Inet6Address;
import java.net.InetAddress;

public final class ServerAddress {
    public static final int DEFAULT_PORT = 19132;

    private final String host;
    private final int port;

    private ServerAddress(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public static ServerAddress parse(String value) {
        if (value == null || value.trim().isEmpty() || !value.equals(value.trim())
                || value.chars().anyMatch(Character::isWhitespace)
                || value.indexOf('/') >= 0 || value.indexOf('\\') >= 0
                || value.indexOf('?') >= 0 || value.indexOf('#') >= 0
                || value.indexOf('@') >= 0) {
            throw new IllegalArgumentException("Server als HOST[:PORT] oder [IPv6]:PORT angeben");
        }

        String host;
        String portText = null;
        if (value.startsWith("[")) {
            int closingBracket = value.indexOf(']');
            if (closingBracket < 0) {
                throw invalidAddress();
            }
            host = value.substring(1, closingBracket);
            String suffix = value.substring(closingBracket + 1);
            if (!suffix.isEmpty()) {
                if (!suffix.startsWith(":") || suffix.length() == 1) {
                    throw invalidAddress();
                }
                portText = suffix.substring(1);
            }
            validateIpv6(host);
        } else {
            int firstColon = value.indexOf(':');
            int lastColon = value.lastIndexOf(':');
            if (firstColon == lastColon && firstColon >= 0) {
                host = value.substring(0, firstColon);
                portText = value.substring(firstColon + 1);
                if (portText.isEmpty()) {
                    throw invalidAddress();
                }
            } else {
                host = value;
                if (firstColon >= 0) {
                    validateIpv6(host);
                }
            }
        }

        if (host.trim().isEmpty() || host.indexOf('[') >= 0 || host.indexOf(']') >= 0) {
            throw invalidAddress();
        }
        int port = portText == null ? DEFAULT_PORT : parsePort(portText);
        return new ServerAddress(host, port);
    }

    public String host() {
        return host;
    }

    public int port() {
        return port;
    }

    @Override
    public String toString() {
        String displayHost = host.indexOf(':') >= 0 ? "[" + host + "]" : host;
        return displayHost + ":" + port;
    }

    private static void validateIpv6(String host) {
        try {
            if (!(InetAddress.getByName(host) instanceof Inet6Address)) {
                throw invalidAddress();
            }
        } catch (Exception exception) {
            throw invalidAddress();
        }
    }

    private static int parsePort(String text) {
        try {
            int port = Integer.parseInt(text);
            if (port < 1 || port > 65535) {
                throw invalidAddress();
            }
            return port;
        } catch (NumberFormatException exception) {
            throw invalidAddress();
        }
    }

    private static IllegalArgumentException invalidAddress() {
        return new IllegalArgumentException("Server als HOST[:PORT] oder [IPv6]:PORT angeben");
    }
}
