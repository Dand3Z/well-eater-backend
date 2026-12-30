package pl.well_eater.security.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.well_eater.exception.ApiException;
import pl.well_eater.exception.ErrorCode;
import pl.well_eater.security.CurrentUser;
import pl.well_eater.security.dto.ChangePasswordRequest;
import pl.well_eater.security.dto.DeleteAccountRequest;
import pl.well_eater.security.dto.TokenResponse;
import pl.well_eater.security.model.RoleEnum;
import pl.well_eater.security.service.LoginService;
import pl.well_eater.security.service.UserService;

/** Operations of the logged-in person on their own account; each one asks for the password again. */
@RestController
@RequestMapping("/api/user/account")
@RequiredArgsConstructor
public class AccountController {

    private final UserService userService;
    private final LoginService loginService;

    /** Ends all sessions; the response starts a new one for the person who made the change. */
    @PostMapping("/change-password")
    public TokenResponse changePassword(@Valid @RequestBody ChangePasswordRequest request, @CurrentUser UserDetails account, HttpServletRequest connection) {
        UserService.requireSupportedLength("newPassword", request.newPassword());
        checkPassword(account, request.currentPassword(), connection);
        userService.changePassword(account.getUsername(), request.newPassword());
        return loginService.logIn(account.getUsername(), request.newPassword(), connection);
    }

    /** With POST, because some proxies drop the body of DELETE. */
    @PostMapping("/delete")
    public ResponseEntity<Void> deleteAccount(@Valid @RequestBody DeleteAccountRequest request, @CurrentUser UserDetails account, HttpServletRequest connection) {
        // The application must not be left without an administrator.
        if (account.getAuthorities().stream().anyMatch(authority -> RoleEnum.ROLE_ADMIN.name().equals(authority.getAuthority()))) {
            throw new ApiException(ErrorCode.ACCESS_DENIED);
        }
        checkPassword(account, request.currentPassword(), connection);
        userService.deleteAccount(account.getUsername());
        return ResponseEntity.noContent().build();
    }

    /** Not 401, because clients treat it as the end of the session. */
    private void checkPassword(UserDetails account, String password, HttpServletRequest connection) {
        try {
            loginService.checkPassword(account.getUsername(), password, connection);
        } catch (BadCredentialsException exception) {
            throw ApiException.invalidField("currentPassword", "INVALID", "Hasło jest nieprawidłowe.");
        }
    }
}
