package com.alumni.alumni_connect.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

@Component
public class KnowledgeCompanionTimingFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(KnowledgeCompanionTimingFilter.class);
    private static final String PATH_PREFIX = "/api/knowledge/companion/conversations/";
    private static final String PATH_SUFFIX = "/messages";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) return true;
        String path = request.getServletPath();
        // MockMvc may leave servletPath blank; fall back to the request URI.
        if (path == null || path.isBlank()) path = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (path != null && contextPath != null && !contextPath.isBlank() && path.startsWith(contextPath))
            path = path.substring(contextPath.length());
        if (path == null || !path.startsWith(PATH_PREFIX) || !path.endsWith(PATH_SUFFIX)) return true;
        String conversationSegment = path.substring(PATH_PREFIX.length(), path.length() - PATH_SUFFIX.length());
        return conversationSegment.isBlank() || conversationSegment.contains("/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        long started = System.nanoTime();
        try {
            filterChain.doFilter(request, response);
        } finally {
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            log.info("Knowledge Companion HTTP timing status={} duration_ms={}", response.getStatus(), durationMs);
        }
    }
}
