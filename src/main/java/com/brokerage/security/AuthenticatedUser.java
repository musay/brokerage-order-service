package com.brokerage.security;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

public final class AuthenticatedUser implements UserDetails, CredentialsContainer {

    public static final String ADMIN = "ADMIN";
    public static final String CUSTOMER = "CUSTOMER";

    private final String username;
    private final Long customerId;
    private final List<GrantedAuthority> authorities;
    private String passwordHash;

    private AuthenticatedUser(String username, String passwordHash, Long customerId, String role) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.customerId = customerId;
        this.authorities = List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }

    public static AuthenticatedUser admin(String username, String passwordHash) {
        return new AuthenticatedUser(username, passwordHash, null, ADMIN);
    }

    public static AuthenticatedUser customer(long customerId, String username, String passwordHash) {
        return new AuthenticatedUser(username, passwordHash, customerId, CUSTOMER);
    }

    public boolean isAdmin() {
        return customerId == null;
    }

    public Optional<Long> customerId() {
        return Optional.ofNullable(customerId);
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public void eraseCredentials() {
        passwordHash = null;
    }
}
