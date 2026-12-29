package pl.well_eater.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;
import pl.well_eater.exception.TooManyAttemptsException;
import pl.well_eater.security.service.UserService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Limits failed logins in 15-minute windows. The strictest limit applies to one account from one address, so that
 * a stranger does not easily lock out the owner; the wider ones stop guessing across accounts or addresses.
 * Counters live in memory: they disappear on restart and are not shared between instances.
 */
@Component
public class LoginLimit {

    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final int PER_ACCOUNT_AND_ADDRESS = 5;
    private static final int PER_ADDRESS = 30;
    private static final int PER_ACCOUNT = 50;
    private static final Duration CLEANUP_INTERVAL = Duration.ofMinutes(1);

    private record Limit(String key, int maximum) {
    }

    private record Window(int failures, Instant end) {
    }

    private final Map<String, Window> windows = new HashMap<>();
    private final Clock clock;
    private Instant nextCleanup = Instant.MIN;

    @Autowired
    public LoginLimit() {
        this(Clock.systemUTC());
    }

    LoginLimit(Clock clock) {
        this.clock = clock;
    }

    /** Runs the password check unless a limit is exceeded; the address may be null when it is unknown. */
    public <T> T guard(String username, String address, Supplier<T> passwordCheck) {
        String account = UserService.canonicalName(username);
        // First in the list is the limit that a successful login resets.
        List<Limit> limits = new ArrayList<>();
        limits.add(new Limit("both " + address + " " + account, PER_ACCOUNT_AND_ADDRESS));
        if (address != null) {
            limits.add(new Limit("address " + address, PER_ADDRESS));
            limits.add(new Limit("account " + account, PER_ACCOUNT));
        }
        // Counted in advance, so that parallel attempts cannot slip through before the first one fails.
        countFailure(limits);
        try {
            T result = passwordCheck.get();
            forgetFailures(limits);
            return result;
        } catch (BadCredentialsException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            withdrawFailure(limits);
            throw exception;
        }
    }

    private synchronized void countFailure(List<Limit> limits) {
        Instant now = clock.instant();
        if (!now.isBefore(nextCleanup)) {
            windows.values().removeIf(window -> !now.isBefore(window.end()));
            nextCleanup = now.plus(CLEANUP_INTERVAL);
        }
        Duration wait = Duration.ZERO;
        for (Limit limit : limits) {
            Window window = windows.get(limit.key());
            if (window != null && now.isBefore(window.end()) && window.failures() >= limit.maximum()) {
                Duration remaining = Duration.between(now, window.end());
                wait = remaining.compareTo(wait) > 0 ? remaining : wait;
            }
        }
        if (!wait.isZero()) {
            throw new TooManyAttemptsException(wait);
        }
        for (Limit limit : limits) {
            windows.compute(limit.key(), (key, window) -> window == null || !now.isBefore(window.end())
                    ? new Window(1, now.plus(WINDOW)) : new Window(window.failures() + 1, window.end()));
        }
    }

    private synchronized void forgetFailures(List<Limit> limits) {
        windows.remove(limits.get(0).key());
        withdrawFailure(limits.subList(1, limits.size()));
    }

    private synchronized void withdrawFailure(List<Limit> limits) {
        for (Limit limit : limits) {
            windows.computeIfPresent(limit.key(), (key, window) -> window.failures() > 1
                    ? new Window(window.failures() - 1, window.end()) : null);
        }
    }

    synchronized int size() {
        return windows.size();
    }
}
