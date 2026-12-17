package com.brokerage.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

/**
 * Slice tests inject the principal directly, so they need no user store. Declaring an empty one stops
 * Spring Boot from creating its default user with a generated password.
 */
@TestConfiguration(proxyBeanMethods = false)
public class NoUsersConfig {

    @Bean
    UserDetailsService noUsers() {
        return username -> {
            throw new UsernameNotFoundException(username);
        };
    }
}
