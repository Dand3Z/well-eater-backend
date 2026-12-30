package pl.well_eater.security.service;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import pl.well_eater.security.ClientAddress;
import pl.well_eater.security.LoginLimit;
import pl.well_eater.security.dto.TokenResponse;

import java.util.stream.Collectors;

/** The only place that checks passwords, so that every check counts towards the login limit. */
@Service
@RequiredArgsConstructor
public class LoginService {

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final LoginLimit loginLimit;
    private final ClientAddress clientAddress;

    public TokenResponse logIn(String username, String password, HttpServletRequest connection) {
        CustomUserDetails account = checkPassword(username, password, connection);
        // The stored name, which may differ in letter case from the typed one.
        Jwt token = jwtService.issueToken(account.getUsername(), account.getSessionKey());
        return new TokenResponse(token.getTokenValue(),
                account.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet()), token.getExpiresAt());
    }

    /** Throws BadCredentialsException for a wrong password. */
    public CustomUserDetails checkPassword(String username, String password, HttpServletRequest connection) {
        return (CustomUserDetails) loginLimit.guard(username, clientAddress.of(connection), () -> authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(username, password))).getPrincipal();
    }
}
