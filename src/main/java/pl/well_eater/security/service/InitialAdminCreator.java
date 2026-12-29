package pl.well_eater.security.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import pl.well_eater.config.InitialAdminProperties;
import pl.well_eater.config.InvalidConfigurationException;
import pl.well_eater.security.model.RoleEnum;
import pl.well_eater.security.model.UserEntity;
import pl.well_eater.security.repository.UserRepository;

import java.util.List;

/** Creates the first administrator; never changes existing accounts. */
@Slf4j
@Component
@RequiredArgsConstructor
public class InitialAdminCreator implements ApplicationRunner {

    private final InitialAdminProperties properties;
    private final UserRepository users;
    private final UserService userService;

    @Override
    public void run(ApplicationArguments arguments) {
        if (users.existsByRolesContaining(RoleEnum.ROLE_ADMIN.name())) {
            if (properties.isConfigured()) {
                log.info("An administrator already exists; {} and {} are ignored and can be removed",
                        InitialAdminProperties.USERNAME_VARIABLE, InitialAdminProperties.PASSWORD_VARIABLE);
            }
            return;
        }
        if (!properties.isConfigured()) {
            log.warn("There is no administrator. To create one, set {} and {} and restart",
                    InitialAdminProperties.USERNAME_VARIABLE, InitialAdminProperties.PASSWORD_VARIABLE);
            return;
        }
        if (userService.existsByUsername(properties.username())) {
            // Somebody else may own this account, so it must not gain administrator rights.
            throw new InvalidConfigurationException(List.of(InitialAdminProperties.USERNAME_VARIABLE
                    + " is the name of an existing regular account; choose another name"));
        }
        UserEntity admin = new UserEntity();
        admin.setUsername(properties.username());
        admin.setPassword(properties.password());
        userService.signUpAdmin(admin);
        log.info("Created the first administrator '{}'; now remove {} and {} from the environment", properties.username(),
                InitialAdminProperties.USERNAME_VARIABLE, InitialAdminProperties.PASSWORD_VARIABLE);
    }
}
