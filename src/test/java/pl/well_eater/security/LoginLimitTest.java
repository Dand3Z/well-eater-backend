package pl.well_eater.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.BadCredentialsException;
import pl.well_eater.config.LoginLimitProperties;
import pl.well_eater.exception.TooManyAttemptsException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class LoginLimitTest {
    private final MovingClock clock = new MovingClock();
    private final LoginLimit limit = new LoginLimit(clock);

    @Test
    void sixthFailureFromOneAddressMustWaitUntilWindowEnds() {
        failTimes(5, "anna", "1.1.1.1");
        clock.now = clock.now.plusSeconds(60);

        assertThat(waitingTime("anna", "1.1.1.1")).isEqualTo(Duration.ofMinutes(14));
        assertThat(limit.guard("anna", "2.2.2.2", () -> "owner")).isEqualTo("owner");

        clock.now = clock.now.plus(Duration.ofMinutes(14));
        assertThat(limit.guard("anna", "1.1.1.1", () -> "later")).isEqualTo("later");
    }

    @Test
    void blockedAttemptDoesNotCheckPassword() {
        failTimes(5, "anna", "1.1.1.1");
        var checks = new AtomicInteger();
        assertThatThrownBy(() -> limit.guard("anna", "1.1.1.1", checks::incrementAndGet)).isInstanceOf(TooManyAttemptsException.class);
        assertThat(checks).hasValue(0);
    }

    @Test
    void successResetsFailuresOfAccountAndNeverCountsAsFailure() {
        for (int i = 0; i < 100; i++) {
            limit.guard("anna", "1.1.1.1", () -> "ok");
        }
        failTimes(4, "anna", "1.1.1.1");
        limit.guard("anna", "1.1.1.1", () -> "ok");
        failTimes(5, "anna", "1.1.1.1");
        waitingTime("anna", "1.1.1.1");
    }

    @Test
    void addressGuessingManyAccountsIsBlocked() {
        for (int i = 0; i < 30; i++) {
            fail("user" + i, "1.1.1.1");
        }
        waitingTime("anna", "1.1.1.1");
        fail("anna", "2.2.2.2");
    }

    @Test
    void accountAttackedFromManyAddressesIsBlocked() {
        for (int i = 0; i < 50; i++) {
            fail("anna", "1.1.1." + i);
        }
        waitingTime("anna", "2.2.2.2");
        fail("bartek", "2.2.2.2");
    }

    @Test
    void unknownAddressIsNotSharedBetweenAccounts() {
        for (int i = 0; i < 100; i++) {
            fail("user" + i, null);
        }
        failTimes(5, "anna", null);
        waitingTime("anna", null);
        fail("bartek", null);
    }

    @Test
    void otherErrorsAreNotCounted() {
        for (int i = 0; i < 100; i++) {
            assertThatThrownBy(() -> limit.guard("anna", "1.1.1.1", () -> {
                throw new IllegalStateException("database is down");
            })).isInstanceOf(IllegalStateException.class);
        }
        fail("anna", "1.1.1.1");
    }

    @Test
    void parallelAttemptsCannotExceedLimit() {
        var checks = new AtomicInteger();
        IntStream.range(0, 200).parallel().forEach(i -> {
            try {
                limit.guard("anna", "1.1.1.1", () -> {
                    checks.incrementAndGet();
                    throw new BadCredentialsException("wrong");
                });
            } catch (BadCredentialsException | TooManyAttemptsException expected) {
                // counted below
            }
        });
        assertThat(checks).hasValue(5);
    }

    @Test
    void finishedWindowsAreForgotten() {
        for (int i = 0; i < 1000; i++) {
            fail("user" + i, null);
        }
        clock.now = clock.now.plus(Duration.ofMinutes(16));
        fail("anna", null);
        assertThat(limit.size()).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
            // configured header, connection, forwarding headers, expected
            "'', 8.8.8.8, -, -, 8.8.8.8",
            "'', 127.0.0.1, -, -, -",
            "'', 10.0.0.5, -, -, -",
            "'', 8.8.8.8, 1.2.3.4, -, -",
            "CF-Connecting-IP, 127.0.0.1, -, 1.2.3.4, 1.2.3.4",
            "CF-Connecting-IP, 127.0.0.1, 9.9.9.9, -, -",
            "CF-Connecting-IP, 127.0.0.1, -, evil.example, -",
            "CF-Connecting-IP, 127.0.0.1, -, '1.2.3.4, 5.6.7.8', -",
            "CF-Connecting-IP, 127.0.0.1, -, 2001:db8:1:2:3:4:5:6, 2001:db8:1:2:0:0:0:0",
            "CF-Connecting-IP, 127.0.0.1, -, 2001:db8:1:2:ffff::1, 2001:db8:1:2:0:0:0:0",
            "CF-Connecting-IP, 127.0.0.1, -, ::ffff:1.2.3.4, 1.2.3.4"})
    void findsClientAddressOnlyWhenItIsCertain(String header, String connection, String forwardedFor, String cloudflare, String expected) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr(connection);
        if (forwardedFor != null) {
            request.addHeader("X-Forwarded-For", forwardedFor);
        }
        if (cloudflare != null) {
            request.addHeader("CF-Connecting-IP", cloudflare);
        }
        assertThat(new ClientAddress(new LoginLimitProperties(header)).of(request)).isEqualTo(expected);
    }

    private void failTimes(int times, String username, String address) {
        for (int i = 0; i < times; i++) {
            fail(username, address);
        }
    }

    private void fail(String username, String address) {
        assertThatThrownBy(() -> limit.guard(username, address, () -> {
            throw new BadCredentialsException("wrong");
        })).isInstanceOf(BadCredentialsException.class);
    }

    private Duration waitingTime(String username, String address) {
        return catchThrowableOfType(TooManyAttemptsException.class, () -> limit.guard(username, address, () -> "ok")).retryAfter();
    }

    private static class MovingClock extends Clock {
        Instant now = Instant.parse("2026-12-29T12:00:00Z");

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
