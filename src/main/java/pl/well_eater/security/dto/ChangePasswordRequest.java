package pl.well_eater.security.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** The current password has no length rules, because older accounts may not meet them. */
public record ChangePasswordRequest(@NotBlank String currentPassword, @NotNull @Size(min = 8) String newPassword) {

    public ChangePasswordRequest {
        newPassword = newPassword == null || newPassword.isBlank() ? null : newPassword;
    }

    @Override
    public String toString() {
        return "ChangePasswordRequest[]";
    }
}
