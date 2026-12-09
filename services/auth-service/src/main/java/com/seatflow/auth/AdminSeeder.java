package com.seatflow.auth;

import com.seatflow.auth.config.AuthProperties;
import com.seatflow.auth.user.Role;
import com.seatflow.auth.user.User;
import com.seatflow.auth.user.UserRepository;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Creates the first admin at startup from ADMIN_EMAIL / ADMIN_PASSWORD, so no password
 * ever sits in a migration file. Does nothing when they are unset or the admin exists.
 */
@Component
public class AdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuthProperties props;

    public AdminSeeder(UserRepository users, PasswordEncoder passwordEncoder, AuthProperties props) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        String email = props.admin().email().trim().toLowerCase(Locale.ROOT);
        String password = props.admin().password();
        if (email.isEmpty() || password.isEmpty()) {
            log.info("ADMIN_EMAIL / ADMIN_PASSWORD not set; skipping admin seed");
            return;
        }
        if (users.existsByEmail(email)) {
            return;
        }
        User admin = users.save(new User(email, passwordEncoder.encode(password), "Administrator", Role.ADMIN));
        // The id, never the email: logs are kept and shared more widely than the database.
        log.info("Created admin user with id {}", admin.getId());
    }
}
