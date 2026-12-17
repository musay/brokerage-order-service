package com.brokerage.security;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class CustomerAccessPolicy {

    public boolean canAccess(Authentication authentication, String customerId) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
            return false;
        }
        if (user.isAdmin()) {
            return true;
        }
        Long requested = parse(customerId);
        return requested != null && user.customerId().map(requested::equals).orElse(false);
    }

    private static Long parse(String customerId) {
        try {
            return customerId == null ? null : Long.valueOf(customerId);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
