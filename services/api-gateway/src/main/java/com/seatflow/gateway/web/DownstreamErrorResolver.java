package com.seatflow.gateway.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

/**
 * Turns "the service behind this route could not be reached" into an answer the user can act on:
 * <ul>
 *   <li>stopped or unreachable service -> 503 "The catalog is temporarily unavailable..."</li>
 *   <li>service did not answer within the read timeout -> 504 "The catalog took too long..."</li>
 * </ul>
 * Both carry Retry-After, so the browser (and people) know trying again later is the right move.
 * Without this, the user got a bare 500 with no explanation.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DownstreamErrorResolver implements HandlerExceptionResolver {

    private static final Logger log = LoggerFactory.getLogger(DownstreamErrorResolver.class);

    static final String RETRY_AFTER_SECONDS = "10";

    /** First path segment after /api/ -> how to name the service to a user. */
    private static final Map<String, String> NAMES = Map.of(
            "auth", "login service",
            "catalog", "catalog",
            "booking", "booking service",
            "payment", "payment service");

    @Override
    public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response, Object handler,
                                         Exception ex) {
        if (!(ex instanceof ResourceAccessException) || response.isCommitted()) {
            return null;   // not a "could not reach the service" problem: let the normal handling deal with it
        }
        String name = serviceName(request.getRequestURI());
        try {
            if (isReadTimeout(ex)) {
                log.warn("{} {} -> {} timed out: {}", request.getMethod(), request.getRequestURI(), name, ex.getMessage());
                response.setHeader("Retry-After", RETRY_AFTER_SECONDS);
                ProblemJson.write(response, HttpStatus.GATEWAY_TIMEOUT, "Service too slow",
                        "The " + name + " took too long to answer. Please try again in a moment.");
            } else {
                log.warn("{} {} -> {} unreachable: {}", request.getMethod(), request.getRequestURI(), name, ex.getMessage());
                response.setHeader("Retry-After", RETRY_AFTER_SECONDS);
                ProblemJson.write(response, HttpStatus.SERVICE_UNAVAILABLE, "Service unavailable",
                        "The " + name + " is temporarily unavailable. Please try again in a moment.");
            }
        } catch (IOException io) {
            log.warn("Could not write the error response: {}", io.toString());
        }
        return new ModelAndView();   // empty view: the response is complete
    }

    /**
     * A read timeout means the service is up but slow (504). Everything else, including a connect
     * timeout, "connection refused" and "unknown host" (a stopped container's name stops resolving
     * in Docker Compose), means it could not be reached at all (503).
     */
    static boolean isReadTimeout(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof HttpConnectTimeoutException || t instanceof ConnectException
                    || t instanceof UnknownHostException || t instanceof NoRouteToHostException) {
                return false;
            }
            if (t instanceof HttpTimeoutException || t instanceof SocketTimeoutException) {
                return true;
            }
        }
        return false;
    }

    static String serviceName(String path) {
        String[] parts = path.split("/");
        // "/api/catalog/zones" -> ["", "api", "catalog", "zones"]
        if (parts.length > 2 && "api".equals(parts[1])) {
            return NAMES.getOrDefault(parts[2], "service");
        }
        return "service";
    }
}
