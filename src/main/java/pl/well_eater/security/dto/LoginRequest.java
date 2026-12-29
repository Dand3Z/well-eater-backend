package pl.well_eater.security.dto;

import jakarta.validation.constraints.NotBlank;

/** Without length rules, because older accounts may not meet them. */
public record LoginRequest(@NotBlank String username, @NotBlank String password) {

    @Override
    public String toString() {
        return "LoginRequest[username=%s]".formatted(username);
    }
}
