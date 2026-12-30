package pl.well_eater.security.service;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import pl.well_eater.exception.ApiException;
import pl.well_eater.security.model.RoleEnum;
import pl.well_eater.security.model.UserEntity;
import pl.well_eater.security.repository.AccountStore;
import pl.well_eater.security.repository.UserRepository;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;



@Service
@RequiredArgsConstructor
public class UserService implements UserDetailsService {

    /** BCrypt does not accept more. */
    private static final int MAX_PASSWORD_BYTES = 72;

    private final UserRepository userRepository;
    private final AccountStore accountStore;
    private final PasswordEncoder passwordEncoder;

    /** The only spelling in which names are stored and searched. */
    public static String canonicalName(String username) {
        return username.strip().toLowerCase(Locale.ROOT);
    }

    public static void requireSupportedLength(String field, String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw ApiException.invalidField(field, "TOO_LONG", "Hasło jest za długie.");
        }
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        String name = canonicalName(username);
        // The database ignores accents, so without the filter "ján" would open the account "jan" and avoid its login limit.
        return userRepository.findByUsername(name).filter(user -> canonicalName(user.getUsername()).equals(name)).map(CustomUserDetails::new)
                .orElseThrow(() -> new UsernameNotFoundException(username));
    }

    public UserEntity signUpUser(UserEntity user) {
        user.setUsername(canonicalName(user.getUsername()));
        user.setPassword(passwordEncoder.encode(user.getPassword()));
        user.setRoles(RoleEnum.ROLE_USER.toString());
        user.setSessionKey(newSessionKey());
        return accountStore.create(user);
    }

    public UserEntity signUpAdmin(UserEntity admin) {
        admin.setUsername(canonicalName(admin.getUsername()));
        admin.setPassword(passwordEncoder.encode(admin.getPassword()));
        admin.setRoles(RoleEnum.ROLE_ADMIN + "," + RoleEnum.ROLE_USER);
        admin.setSessionKey(newSessionKey());
        return accountStore.create(admin);
    }

    /** Also ends all sessions of the account. */
    public void changePassword(String username, String newPassword) {
        userRepository.changePassword(username, passwordEncoder.encode(newPassword), newSessionKey());
    }

    /** Deletes the diary too; products added to the shared catalogue lose the name of the author. */
    public void deleteAccount(String username) {
        accountStore.delete(username);
    }

    private static String newSessionKey() {
        return UUID.randomUUID().toString();
    }

    public boolean existsByUsername(String username) {
        return userRepository.existsByUsername(canonicalName(username));
    }
}
