package ph.civiccare.config.ratelimit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Slows down guessing. ID numbers are guessable, so an establishment can only check so many per minute;
 * login and the other public forms are limited per visitor address. Turn off with civiccare.rate-limit.enabled=false.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long MINUTE = 60_000L;

    private record Rule(String path, boolean perUser, SlidingWindowLimiter limiter) {
    }

    private final List<Rule> rules = List.of(
            new Rule("/api/v1/id-verifications", true, new SlidingWindowLimiter(30, MINUTE)),
            new Rule("/api/v1/discounts", true, new SlidingWindowLimiter(60, MINUTE)),
            new Rule("/api/v1/auth/login", false, new SlidingWindowLimiter(10, MINUTE)),
            new Rule("/api/v1/auth/signup", false, new SlidingWindowLimiter(10, MINUTE)),
            new Rule("/api/v1/auth/forgot-password", false, new SlidingWindowLimiter(5, MINUTE)),
            new Rule("/api/v1/auth/reset-password", false, new SlidingWindowLimiter(10, MINUTE)),
            new Rule("/api/v1/auth/access-request", false, new SlidingWindowLimiter(5, MINUTE)));

    private final boolean enabled;
    private final Clock clock;

    public RateLimitFilter(@Value("${civiccare.rate-limit.enabled:true}") boolean enabled, Clock clock) {
        this.enabled = enabled;
        this.clock = clock;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !enabled || !"POST".equals(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        for (Rule rule : rules) {
            if (rule.path().equals(path)) {
                String key = rule.perUser() ? userKey(request) : request.getRemoteAddr();
                if (!rule.limiter().tryAcquire(key, clock.millis())) {
                    tooMany(response);
                    return;
                }
                break;
            }
        }
        chain.doFilter(request, response);
    }

    /** Signed-in user if there is one (this filter runs after authentication), otherwise the address. */
    private static String userKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getName())
                ? "user:" + auth.getName() : "ip:" + request.getRemoteAddr();
    }

    private static void tooMany(HttpServletResponse response) throws IOException {
        response.setStatus(429);
        response.setHeader("Retry-After", "60");
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write("{\"title\":\"Too many requests\",\"status\":429,"
                + "\"detail\":\"Too many attempts. Please wait a minute and try again.\"}");
    }
}
