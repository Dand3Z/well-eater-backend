package pl.well_eater.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/** Header in which a trusted proxy puts the single address of the client; empty when clients connect directly. */
@ConfigurationProperties("login-limit")
public record LoginLimitProperties(String clientIpHeader) {

    private static final String VARIABLE = "WELL_EATER_CLIENT_IP_HEADER";

    public LoginLimitProperties {
        clientIpHeader = clientIpHeader == null ? "" : clientIpHeader.strip();
    }

    List<String> problems() {
        if (clientIpHeader.equalsIgnoreCase("X-Forwarded-For") || clientIpHeader.equalsIgnoreCase("Forwarded")) {
            return List.of(VARIABLE + " must name a header with a single address set by the proxy, e.g. CF-Connecting-IP or X-Real-IP; clients can forge "
                    + clientIpHeader);
        }
        if (!clientIpHeader.matches("[A-Za-z0-9-]*")) {
            return List.of(VARIABLE + " is not a header name, e.g. CF-Connecting-IP");
        }
        return List.of();
    }
}
