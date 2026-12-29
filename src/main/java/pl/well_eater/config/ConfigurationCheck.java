package pl.well_eater.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.util.ArrayList;
import java.util.List;

/**
 * Stops the application before it connects to the database when the configuration is incomplete or unsafe,
 * and reports all problems at once.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({DatabaseProperties.class, JwtProperties.class, CorsProperties.class, InitialAdminProperties.class, LoginLimitProperties.class})
public class ConfigurationCheck {

    @Bean
    static BeanFactoryPostProcessor validateConfiguration(Environment environment) {
        return (ConfigurableListableBeanFactory beanFactory) -> {
            List<String> problems = new ArrayList<>();
            if (environment.acceptsProfiles(Profiles.of("prod & local"))) {
                problems.add("Profiles 'prod' and 'local' cannot be active together; check SPRING_PROFILES_ACTIVE");
            }
            Binder binder = Binder.get(environment);
            problems.addAll(binder.bindOrCreate("database", DatabaseProperties.class).problems());
            problems.addAll(binder.bindOrCreate("jwt", JwtProperties.class).problems());
            problems.addAll(binder.bindOrCreate("cors", CorsProperties.class).problems());
            problems.addAll(binder.bindOrCreate("initial-admin", InitialAdminProperties.class).problems());
            problems.addAll(binder.bindOrCreate("login-limit", LoginLimitProperties.class).problems());
            if (!problems.isEmpty()) {
                throw new InvalidConfigurationException(problems);
            }
        };
    }

    static void requireValue(List<String> problems, String variable, String value) {
        if (value == null || value.isBlank()) {
            problems.add(variable + " is not set");
        }
    }
}
