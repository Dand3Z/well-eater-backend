package pl.well_eater.security;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import pl.well_eater.config.LoginLimitProperties;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;

/**
 * Address of the client, or null when it is uncertain. A proxy hides clients behind its own address, and treating
 * that address as the client would let one attacker block everybody.
 */
@Component
@RequiredArgsConstructor
public class ClientAddress {

    private final LoginLimitProperties properties;

    public String of(HttpServletRequest request) {
        if (!properties.clientIpHeader().isEmpty()) {
            return normalize(request.getHeader(properties.clientIpHeader()));
        }
        boolean forwarded = request.getHeader("X-Forwarded-For") != null || request.getHeader("Forwarded") != null;
        InetAddress connection = parse(request.getRemoteAddr());
        if (forwarded || connection == null || connection.isLoopbackAddress() || connection.isSiteLocalAddress()) {
            return null;
        }
        return normalize(request.getRemoteAddr());
    }

    private static String normalize(String value) {
        InetAddress address = parse(value);
        if (address instanceof Inet6Address) {
            // One IPv6 user usually has a whole /64 network and could change the address with every attempt.
            byte[] bytes = address.getAddress();
            Arrays.fill(bytes, 8, 16, (byte) 0);
            try {
                return InetAddress.getByAddress(bytes).getHostAddress();
            } catch (UnknownHostException exception) {
                throw new IllegalStateException(exception);
            }
        }
        return address == null ? null : address.getHostAddress();
    }

    /** Accepts only numeric addresses, because InetAddress would ask DNS about anything else. */
    private static InetAddress parse(String value) {
        if (value == null || !value.matches("[0-9.]+|[0-9a-fA-F.]*:[0-9a-fA-F:.]+(%\\w+)?")) {
            return null;
        }
        try {
            return InetAddress.getByName(value);
        } catch (UnknownHostException exception) {
            return null;
        }
    }
}
