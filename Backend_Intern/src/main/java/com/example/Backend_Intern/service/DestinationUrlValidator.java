package com.example.Backend_Intern.service;

import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;

@Component
public class DestinationUrlValidator {
    public URI validate(String destinationUrl) {
        final URI uri;
        try {
            uri = URI.create(destinationUrl);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("destinationUrl must be a valid public HTTP or HTTPS URL", ex);
        }

        String scheme = uri.getScheme();
        if (!uri.isAbsolute()
                || scheme == null
                || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                || uri.getHost() == null
                || uri.getUserInfo() != null
                || uri.getFragment() != null
                || uri.getPort() == 0
                || uri.getPort() > 65535) {
            throw new IllegalArgumentException("destinationUrl must be a valid public HTTP or HTTPS URL");
        }

        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (isLocalHostname(host)) {
            throw new IllegalArgumentException("destinationUrl must not target a local or private address");
        }

        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0) {
                throw new IllegalArgumentException("destinationUrl host did not resolve");
            }
            for (InetAddress address : addresses) {
                if (isNonPublicAddress(address)) {
                    throw new IllegalArgumentException("destinationUrl must not target a local or private address");
                }
            }
        } catch (UnknownHostException ex) {
            throw new IllegalArgumentException("destinationUrl host did not resolve", ex);
        }
        return uri;
    }

    private boolean isLocalHostname(String host) {
        return host.equals("localhost")
                || host.endsWith(".localhost")
                || host.endsWith(".local")
                || host.endsWith(".internal");
    }

    private boolean isNonPublicAddress(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }

        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xff;
            int second = bytes[1] & 0xff;
            int third = bytes[2] & 0xff;
            return first == 0
                    || first == 10
                    || first == 127
                    || (first == 100 && second >= 64 && second <= 127)
                    || (first == 169 && second == 254)
                    || (first == 172 && second >= 16 && second <= 31)
                    || (first == 192 && (second == 0 || second == 168))
                    || (first == 192 && second == 88 && third == 99)
                    || (first == 198 && (second == 18 || second == 19 || second == 51))
                    || (first == 203 && second == 0 && third == 113)
                    || first >= 224;
        }

        if (bytes.length == 16) {
            boolean ipv4Mapped = true;
            for (int i = 0; i < 10; i++) {
                ipv4Mapped &= bytes[i] == 0;
            }
            ipv4Mapped &= (bytes[10] & 0xff) == 0xff && (bytes[11] & 0xff) == 0xff;
            if (ipv4Mapped) {
                try {
                    return isNonPublicAddress(InetAddress.getByAddress(new byte[]{
                            bytes[12], bytes[13], bytes[14], bytes[15]
                    }));
                } catch (UnknownHostException impossible) {
                    throw new IllegalStateException(impossible);
                }
            }

            int first = bytes[0] & 0xff;
            boolean uniqueLocal = (first & 0xfe) == 0xfc;
            boolean documentation = first == 0x20 && (bytes[1] & 0xff) == 0x01
                    && (bytes[2] & 0xff) == 0x0d && (bytes[3] & 0xff) == 0xb8;
            boolean protocolAssignment = first == 0x20 && (bytes[1] & 0xff) == 0x01
                    && (bytes[2] & 0xff) <= 0x01;
            boolean sixToFour = first == 0x20 && (bytes[1] & 0xff) == 0x02;
            boolean documentationV2 = first == 0x3f && (bytes[1] & 0xf0) == 0xf0;
            boolean discardOnly = first == 0x01;
            boolean unspecifiedOrCompatible = true;
            for (int i = 0; i < 12; i++) {
                unspecifiedOrCompatible &= bytes[i] == 0;
            }
            return uniqueLocal || documentation || protocolAssignment || sixToFour
                    || documentationV2 || discardOnly || unspecifiedOrCompatible;
        }
        return true;
    }
}
