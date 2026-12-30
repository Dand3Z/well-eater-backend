package pl.well_eater.security.service;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import pl.well_eater.security.model.RoleEnum;
import pl.well_eater.security.model.UserEntity;
import pl.well_eater.security.repository.UserRepository;

import java.util.Locale;



@Service
@RequiredArgsConstructor
public class UserService implements UserDetailsService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    /** The only spelling in which names are stored and searched. */
    public static String canonicalName(String username) {
        return username.strip().toLowerCase(Locale.ROOT);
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
        return userRepository.save(user);
    }

    public UserEntity signUpAdmin(UserEntity admin) {
        admin.setUsername(canonicalName(admin.getUsername()));
        admin.setPassword(passwordEncoder.encode(admin.getPassword()));
        admin.setRoles(RoleEnum.ROLE_ADMIN + "," + RoleEnum.ROLE_USER);
        return userRepository.save(admin);
    }

    public boolean existsByUsername(String username) {
        return userRepository.existsByUsername(canonicalName(username));
    }
}
