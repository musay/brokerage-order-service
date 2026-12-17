package com.brokerage.security;

import com.brokerage.customer.infrastructure.CustomerRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class BrokerageUserDetailsService implements UserDetailsService {

    private final CustomerRepository customers;
    private final String adminUsername;
    private final String adminPasswordHash;

    public BrokerageUserDetailsService(CustomerRepository customers, SecurityProperties properties,
            PasswordEncoder passwordEncoder) {
        this.customers = customers;
        this.adminUsername = properties.admin().username();
        this.adminPasswordHash = passwordEncoder.encode(properties.admin().password());
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        if (adminUsername.equals(username)) {
            return AuthenticatedUser.admin(adminUsername, adminPasswordHash);
        }
        return customers.findByUsername(username)
                .map(customer -> AuthenticatedUser.customer(customer.getId(), customer.getUsername(),
                        customer.getPasswordHash()))
                .orElseThrow(() -> new UsernameNotFoundException("Bad credentials"));
    }
}
