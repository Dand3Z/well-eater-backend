package pl.well_eater.security.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import pl.well_eater.security.service.UserService;

/** Rules for new accounts; blank values are treated as missing. */
public record SignupRequest(@NotNull @Size(min = 5, max = 50) String username, @NotNull @Size(min = 8) String password) {

    public SignupRequest {
        username = username == null || username.isBlank() ? null : UserService.canonicalName(username);
        password = password == null || password.isBlank() ? null : password;
    }

    @Override
    public String toString() {
        return "SignupRequest[username=%s]".formatted(username);
    }
}
