package pl.well_eater.security.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.well_eater.exception.ApiException;
import pl.well_eater.exception.ErrorCode;
import pl.well_eater.security.dto.LoginRequest;
import pl.well_eater.security.dto.SignupRequest;
import pl.well_eater.security.dto.TokenResponse;
import pl.well_eater.security.model.UserEntity;
import pl.well_eater.security.service.LoginService;
import pl.well_eater.security.service.ReservedUsernames;
import pl.well_eater.security.service.UserService;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final LoginService loginService;

    @PostMapping("/signup")
    public ResponseEntity<?> signupUser(@Valid @RequestBody SignupRequest request) {
        UserService.requireSupportedLength("password", request.password());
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
    public TokenResponse authenticateUser(@Valid @RequestBody LoginRequest request, HttpServletRequest connection) {
        return loginService.logIn(request.username(), request.password(), connection);
    }

}
