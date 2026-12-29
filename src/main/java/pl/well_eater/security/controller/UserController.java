package pl.well_eater.security.controller;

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
import pl.well_eater.security.dto.AuthRequest;
import pl.well_eater.security.dto.TokenResponse;
import pl.well_eater.security.model.UserEntity;
import pl.well_eater.security.service.JwtService;
import pl.well_eater.security.service.ReservedUsernames;
import pl.well_eater.security.service.UserService;

import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;

    @PostMapping("/signup")
    public ResponseEntity<?> signupUser(@Valid @RequestBody AuthRequest request) {
        if (ReservedUsernames.isReserved(request.getUsername()) || userService.existsByUsername(request.getUsername())) {
            throw new ApiException(ErrorCode.USERNAME_TAKEN);
        }

        UserEntity user = new UserEntity();
        user.setUsername(request.getUsername());
        user.setPassword(request.getPassword());
        userService.signUpUser(user);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @PostMapping("/login")
    public ResponseEntity<?> authenticateUser(@Valid @RequestBody AuthRequest request) {
        Authentication account = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.getUsername(), request.getPassword())
        );

        // The stored name, which may differ in letter case from the typed one.
        Jwt token = jwtService.issueToken(account.getName());
        Set<String> roles = account.getAuthorities()
                .stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
        return ResponseEntity.ok(new TokenResponse(token.getTokenValue(), roles, token.getExpiresAt()));
    }

}
