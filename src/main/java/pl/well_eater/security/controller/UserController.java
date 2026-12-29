package pl.well_eater.security.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.well_eater.exception.ApiException;
import pl.well_eater.exception.ErrorCode;
import pl.well_eater.security.ClientAddress;
import pl.well_eater.security.LoginLimit;
import pl.well_eater.security.dto.LoginRequest;
import pl.well_eater.security.dto.SignupRequest;
import pl.well_eater.security.dto.TokenResponse;
import pl.well_eater.security.model.UserEntity;
import pl.well_eater.security.service.JwtService;
import pl.well_eater.security.service.ReservedUsernames;
import pl.well_eater.security.service.UserService;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class UserController {

    /** BCrypt does not accept more. */
    private static final int MAX_PASSWORD_BYTES = 72;

    private final UserService userService;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;
    private final LoginLimit loginLimit;
    private final ClientAddress clientAddress;

    @PostMapping("/signup")
    public ResponseEntity<?> signupUser(@Valid @RequestBody SignupRequest request) {
        if (request.password().getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw ApiException.invalidField("password", "TOO_LONG", "Hasło jest za długie.");
        }
        if (ReservedUsernames.isReserved(request.username()) || userService.existsByUsername(request.username())) {
            throw new ApiException(ErrorCode.USERNAME_TAKEN);
        }

        UserEntity user = new UserEntity();
        user.setUsername(request.username());
        user.setPassword(request.password());
        userService.signUpUser(user);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @PostMapping("/login")
    public ResponseEntity<?> authenticateUser(@Valid @RequestBody LoginRequest request, HttpServletRequest connection) {
        Authentication account = loginLimit.guard(request.username(), clientAddress.of(connection), () -> authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.username(), request.password())
        ));

        // The stored name, which may differ in letter case from the typed one.
        Jwt token = jwtService.issueToken(account.getName());
        Set<String> roles = account.getAuthorities()
                .stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
        return ResponseEntity.ok(new TokenResponse(token.getTokenValue(), roles, token.getExpiresAt()));
    }

}
