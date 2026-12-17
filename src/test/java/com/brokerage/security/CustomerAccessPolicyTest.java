package com.brokerage.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class CustomerAccessPolicyTest {

    private final CustomerAccessPolicy policy = new CustomerAccessPolicy();

    private static Authentication authenticated(AuthenticatedUser user) {
        return UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
    }

    @Test
    @DisplayName("BR-19: the admin may access every customer")
    void admin() {
        Authentication admin = authenticated(AuthenticatedUser.admin("admin", "hash"));

        assertThat(policy.canAccess(admin, "1")).isTrue();
        assertThat(policy.canAccess(admin, "999")).isTrue();
    }

    @ParameterizedTest(name = "path customerId \"{0}\" -> {1}")
    @CsvSource({"7, true", "007, true", "8, false", "abc, false", "'', false"})
    @DisplayName("BR-19: a customer may only access their own id")
    void customer(String pathCustomerId, boolean allowed) {
        Authentication customer = authenticated(AuthenticatedUser.customer(7L, "alice", "hash"));

        assertThat(policy.canAccess(customer, pathCustomerId)).isEqualTo(allowed);
    }

    @Test
    @DisplayName("BR-18: anonymous and missing authentications are denied")
    void anonymous() {
        Authentication anonymous = new AnonymousAuthenticationToken("key", "anonymousUser",
                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));

        assertThat(policy.canAccess(anonymous, "7")).isFalse();
        assertThat(policy.canAccess(null, "7")).isFalse();
        assertThat(policy.canAccess(authenticated(AuthenticatedUser.customer(7L, "alice", "hash")), null)).isFalse();
    }
}
