package kz.kaznu.diplom.processplatform.user;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import kz.kaznu.diplom.processplatform.billing.BillingService;
import kz.kaznu.diplom.processplatform.security.InvalidTenantClaimException;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Set;

/**
 * Records every API caller in the user directory and applies the seat limit of the tariff plan to requests that
 * change processes or tasks.
 */
@Configuration
public class UserTrackingInterceptor implements WebMvcConfigurer, HandlerInterceptor {

    private static final Set<String> READING = Set.of("GET", "HEAD", "OPTIONS");
    /** Changes that every user may make, with or without a seat: own settings and the tariff itself. */
    private static final String[] ALWAYS_ALLOWED = {
            "/api/v1/me/", "/api/v1/notifications/", "/api/v1/billing/"};

    private final CurrentUserResolver users;
    private final UserDirectory directory;
    private final BillingService billing;

    public UserTrackingInterceptor(CurrentUserResolver users, UserDirectory directory, BillingService billing) {
        this.users = users;
        this.directory = directory;
        this.billing = billing;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/v1/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) return true;
        CurrentUser user;
        try {
            user = users.resolve(authentication);
        } catch (InvalidTenantClaimException exception) {
            return true; // the controller rejects the request
        }
        directory.record(user);
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!READING.contains(request.getMethod()) && user.canWrite() && !isAlwaysAllowed(path)) {
            billing.requireSeat(user.tenantId(), user.userId());
        }
        return true;
    }

    private static boolean isAlwaysAllowed(String path) {
        for (String prefix : ALWAYS_ALLOWED) {
            if (path.startsWith(prefix)) return true;
        }
        return false;
    }
}
