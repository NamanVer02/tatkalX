package com.tatkalx.auth;

import com.tatkalx.users.Role;
import com.tatkalx.users.User;
import com.tatkalx.users.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

@Component
@Profile({"dev", "local"})
public class DevOperatorSeeder implements ApplicationRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final String operatorEmail;
    private final String operatorPassword;

    public DevOperatorSeeder(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            Clock clock,
            @Value("${tatkalx.seed.operator-email}") String operatorEmail,
            @Value("${tatkalx.seed.operator-password}") String operatorPassword) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.operatorEmail = operatorEmail.trim().toLowerCase();
        this.operatorPassword = operatorPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!userRepository.existsByEmail(operatorEmail)) {
            User operator = new User(
                    UUID.randomUUID(),
                    operatorEmail,
                    passwordEncoder.encode(operatorPassword),
                    Role.OPERATOR,
                    clock.instant()
            );
            userRepository.save(operator);
        }
    }
}
