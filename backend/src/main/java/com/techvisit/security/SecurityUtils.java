package com.techvisit.security;

import com.techvisit.exception.UnauthorizedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static TechVisitUserPrincipal requireCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof TechVisitUserPrincipal principal)) {
            throw new UnauthorizedException("Authentication is required.");
        }
        return principal;
    }
}
