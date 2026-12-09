package com.seatflow.gateway.ratelimit;

import com.seatflow.gateway.ratelimit.RateLimitProperties.CountBy;
import com.seatflow.gateway.ratelimit.RateLimitProperties.Rule;
import com.seatflow.gateway.web.ProblemJson;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Limits how often the sensitive endpoints can be called (login, register, refresh, holds, pay).
 * Runs after Spring Security, so it knows who the user is and never counts requests that security
 * already turned away. Over the limit: 429 with Retry-After and a clear message.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    /** A rule with its path parsed and its bucket shape built once. */
    private record CompiledRule(Rule rule, PathPattern pattern, BucketConfiguration bucket) {
        boolean matches(HttpServletRequest request) {
            return rule.method().equalsIgnoreCase(request.getMethod())
                    && pattern.matches(PathContainer.parsePath(request.getRequestURI()));
        }
    }

    private final List<CompiledRule> rules;
    private final RedisBuckets buckets;

    public RateLimitFilter(RateLimitProperties properties, RedisBuckets buckets) {
        this.buckets = buckets;
        this.rules = !properties.enabled() ? List.of() : properties.rules().stream()
                .map(r -> new CompiledRule(r, PathPatternParser.defaultInstance.parse(r.path()),
                        BucketConfiguration.builder()
                                // capacity requests, refilled evenly over the period (e.g. 10 per minute)
                                .addLimit(Bandwidth.builder().capacity(r.capacity())
                                        .refillGreedy(r.capacity(), r.period()).build())
                                .build()))
                .toList();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        for (CompiledRule rule : rules) {
            if (rule.matches(request)) {
                String key = "ratelimit:" + rule.rule().name() + ":" + whoIsAsking(rule.rule().countBy(), request);
                Optional<ConsumptionProbe> probe = buckets.tryConsume(key, rule.bucket());
                // Empty: Redis is down, so we let the request through (fail open).
                if (probe.isPresent() && !probe.get().isConsumed()) {
                    reject(response, probe.get());
                    return;
                }
                break;   // one rule per request
            }
        }
        chain.doFilter(request, response);
    }

    /**
     * Per user when we know who it is (the id from the verified token, which nobody can fake);
     * otherwise per client IP. The IP comes from getRemoteAddr(): Tomcat fills it from
     * X-Forwarded-For only when the request came through a trusted proxy (nginx), see
     * server.forward-headers-strategy=native.
     */
    static String whoIsAsking(CountBy countBy, HttpServletRequest request) {
        if (countBy == CountBy.USER) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth instanceof JwtAuthenticationToken jwt) {
                return "user:" + jwt.getName();
            }
        }
        return "ip:" + request.getRemoteAddr();
    }

    private static void reject(HttpServletResponse response, ConsumptionProbe probe) throws IOException {
        long seconds = Math.max(1, (probe.getNanosToWaitForRefill() + 999_999_999L) / 1_000_000_000L);
        response.setHeader("Retry-After", String.valueOf(seconds));
        ProblemJson.write(response, HttpStatus.TOO_MANY_REQUESTS, "Too many requests",
                "Too many attempts. Please wait " + seconds + " seconds and try again.");
    }
}
