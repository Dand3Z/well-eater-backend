package pl.well_eater.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Addresses of the frontends whose pages may call this API. */
@ConfigurationProperties("cors")
public record CorsProperties(List<String> allowedOrigins, boolean httpsOnly) {

    private static final String VARIABLE = "WELL_EATER_CORS_ALLOWED_ORIGINS";
    private static final Pattern ORIGIN = Pattern.compile("https?://[a-z0-9.-]+(:\\d+)?");

    public CorsProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
    }

    List<String> problems() {
        if (allowedOrigins.isEmpty()) {
            return List.of(VARIABLE + " is not set; list the frontend addresses, separated by commas, e.g. https://example.com");
        }
        List<String> problems = new ArrayList<>();
        for (String origin : allowedOrigins) {
            if (!ORIGIN.matcher(origin).matches()) {
                problems.add(VARIABLE + " contains '" + origin + "'; expected lowercase scheme and host only, without path, trailing slash or *, e.g. https://example.com");
            } else if (httpsOnly && !origin.startsWith("https://")) {
                problems.add(VARIABLE + " contains '" + origin + "'; production allows only https://");
            }
        }
        return problems;
    }
}
