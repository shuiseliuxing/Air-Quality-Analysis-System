package com.sslx.aqas.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class SecurityUtils {

    public static AuthUserDetails getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getDetails() instanceof AuthUserDetails) {
            return (AuthUserDetails) auth.getDetails();
        }
        return null;
    }

    public static Long getCurrentUserId() {
        AuthUserDetails user = getCurrentUser();
        return user != null ? user.getUserId() : null;
    }
}
