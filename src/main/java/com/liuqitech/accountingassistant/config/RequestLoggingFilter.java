package com.liuqitech.accountingassistant.config;

import com.liuqitech.accountingassistant.security.ClientIpResolver;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** 记录 HTTP 访问摘要，包括真实客户端 IP 与清洗后的 User-Agent。 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RequestLoggingFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);

    private final ClientIpResolver clientIpResolver;

    public RequestLoggingFilter(ClientIpResolver clientIpResolver) {
        this.clientIpResolver = clientIpResolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            long durationMs = (System.nanoTime() - start) / 1_000_000;
            ClientIpResolver.Resolved resolved = clientIpResolver.resolve(request);
            String userAgent = ClientIpResolver.sanitizeHeaderValue(request.getHeader("User-Agent"), 256);
            log.info("http request method={} path={} status={} duration_ms={} remote_ip={} client_ip={} user_agent={}",
                    request.getMethod(), request.getRequestURI(), response.getStatus(), durationMs,
                    resolved.remoteIp(), resolved.clientIp(), userAgent);
        }
    }
}
