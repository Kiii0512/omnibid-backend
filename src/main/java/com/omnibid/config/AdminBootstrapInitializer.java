package com.omnibid.config;

import com.omnibid.entity.User;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Locale;

@Slf4j
@Component
@RequiredArgsConstructor
public class AdminBootstrapInitializer implements ApplicationRunner {

    static final String DEFAULT_ADMIN_EMAIL = "admin@omnibid.local";
    static final String PLACEHOLDER_PASSWORD = "CHANGE_ME_TO_A_STRONG_PASSWORD";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.security.admin.email:" + DEFAULT_ADMIN_EMAIL + "}")
    private String adminEmail = DEFAULT_ADMIN_EMAIL;

    @Value("${app.security.admin.full-name:Quản trị viên}")
    private String adminFullName = "Quản trị viên";

    @Value("${app.security.admin.initial-password:}")
    private String initialAdminPassword;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        String normalizedEmail = StringUtils.hasText(adminEmail)
                ? adminEmail.trim().toLowerCase(Locale.ROOT)
                : DEFAULT_ADMIN_EMAIL;

        if (userRepository.existsByEmail(normalizedEmail)) {
            log.debug("Initial ADMIN account '{}' already exists; skipping bootstrap.", normalizedEmail);
            return;
        }

        if (!StringUtils.hasText(initialAdminPassword)
                || PLACEHOLDER_PASSWORD.equals(initialAdminPassword.trim())) {
            throw new IllegalStateException(
                    "ADMIN_INITIAL_PASSWORD must be configured (and must not use the placeholder value) "
                            + "to bootstrap the initial ADMIN account '" + normalizedEmail + "'."
            );
        }

        User admin = User.builder()
                .fullName(StringUtils.hasText(adminFullName) ? adminFullName.trim() : "Quản trị viên")
                .email(normalizedEmail)
                .passwordHash(passwordEncoder.encode(initialAdminPassword))
                .role(UserRole.ADMIN)
                .status(UserStatus.ACTIVE)
                .tokenVersion(0)
                .emailVerifiedAt(Instant.now())
                .build();

        userRepository.save(admin);
        log.info("Bootstrapped initial ADMIN account '{}' from ADMIN_INITIAL_PASSWORD.", normalizedEmail);
    }
}
