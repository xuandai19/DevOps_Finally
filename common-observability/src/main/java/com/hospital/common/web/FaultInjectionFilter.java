package com.hospital.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Công cụ mô phỏng sự cố (chỉ bật khi app.fault.enabled=true): trả lỗi 500 ngẫu nhiên và/hoặc
 * làm chậm request. Dùng cho kịch bản demo cảnh báo "tỷ lệ lỗi tăng" và "release lỗi → rollback".
 */
public class FaultInjectionFilter extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger(FaultInjectionFilter.class);

    private final double errorRate;
    private final long delayMs;

    public FaultInjectionFilter(double errorRate, long delayMs) {
        this.errorRate = Math.max(0.0, Math.min(1.0, errorRate));
        this.delayMs = Math.max(0L, delayMs);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (request.getRequestURI().startsWith("/actuator")) {
            chain.doFilter(request, response);
            return;
        }
        if (delayMs > 0) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (errorRate > 0 && ThreadLocalRandom.current().nextDouble() < errorRate) {
            LOG.warn("fault_injected path={} errorRate={}", request.getRequestURI(), errorRate);
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            response.setContentType("application/json");
            response.getWriter().write("{\"status\":500,\"code\":\"FAULT_INJECTED\","
                    + "\"message\":\"Lỗi được mô phỏng có chủ đích\"}");
            return;
        }
        chain.doFilter(request, response);
    }
}
