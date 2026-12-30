package pl.well_eater.security.config;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.HandlerExceptionResolver;
import pl.well_eater.exception.ApiException;
import pl.well_eater.exception.ErrorCode;
import pl.well_eater.security.model.RoleEnum;
import pl.well_eater.security.service.CustomUserDetails;
import pl.well_eater.security.service.JwtService;

import java.util.Objects;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    /** Everything a guest may do; any other address requires a role or is closed. */
    private static final String[] PUBLIC_POST = {"/api/auth/signup", "/api/auth/login"};
    private static final String[] PUBLIC_GET = {
            "/actuator/health",
            "/api/user/food/search/by-text",
            "/api/user/food/search/by-type",
            "/api/user/food/search/by-category",
            "/api/user/food/search/by-category-and-type"};

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, UserDetailsService accounts,
                                           @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) throws Exception {
        return http.authorizeHttpRequests((auth) ->
                auth.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                    .requestMatchers(HttpMethod.POST, PUBLIC_POST).permitAll()
                    .requestMatchers(HttpMethod.GET, PUBLIC_GET).permitAll()
                    .requestMatchers("/api/user/**").hasRole(RoleEnum.ROLE_USER.value)
                    .requestMatchers("/api/admin/**").hasRole(RoleEnum.ROLE_ADMIN.value)
                    .anyRequest().denyAll()
                )
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .csrf(AbstractHttpConfigurer::disable)
                .exceptionHandling((exceptionHandling) -> exceptionHandling
                        .authenticationEntryPoint((request, response, exception) -> exceptionResolver.resolveException(request, response, null, exception))
                        .accessDeniedHandler((request, response, exception) -> exceptionResolver.resolveException(request, response, null, exception)))
                .cors(Customizer.withDefaults())
                .sessionManagement((session) -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .oauth2ResourceServer((resourceServer) -> resourceServer
                        .authenticationEntryPoint((request, response, exception) -> exceptionResolver.resolveException(request, response, null, new ApiException(ErrorCode.INVALID_TOKEN)))
                        .jwt((jwt) -> jwt.jwtAuthenticationConverter((token) -> currentAccount(accounts, token))))
                .build();
    }

    /** Reads the account on every request, so a deleted account, a removed role or a changed password works at once. */
    private static AbstractAuthenticationToken currentAccount(UserDetailsService accounts, Jwt token) {
        UserDetails account = accounts.loadUserByUsername(token.getSubject());
        String sessionKey = account instanceof CustomUserDetails details ? details.getSessionKey() : null;
        if (!Objects.equals(sessionKey, token.getClaimAsString(JwtService.SESSION_KEY))) {
            throw new InvalidBearerTokenException("The session has ended");
        }
        return UsernamePasswordAuthenticationToken.authenticated(account, null, account.getAuthorities());
    }

    @Bean
    public AuthenticationProvider authenticationProvider(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider authenticationProvider = new DaoAuthenticationProvider(userDetailsService);
        authenticationProvider.setPasswordEncoder(passwordEncoder);
        return authenticationProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }
}
