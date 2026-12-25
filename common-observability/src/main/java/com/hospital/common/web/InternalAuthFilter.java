package com.hospital.common.web;

import com.hospital.common.correlation.CorrelationIds;
import com.hospital.common.security.CurrentUser;
import com.hospital.common.security.InternalAuth;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

/** Xác minh chữ ký request nội bộ trước khi request đi vào controller. */
public class InternalAuthFilter extends OncePerRequestFilter {

    private static final Logger LOG = LoggerFactory.getLogger(InternalAuthFilter.class);
    private final InternalAuth auth;

    public InternalAuthFilter(InternalAuth auth) {
        this.auth = auth;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath()
                + (request.getPathInfo() == null ? "" : request.getPathInfo());
        return path.startsWith("/actuator/") || path.equals("/internal/alertmanager/webhook");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        byte[] body = request.getInputStream().readNBytes(InternalAuth.MAX_SIGNED_BODY_BYTES + 1);
        if (body.length > InternalAuth.MAX_SIGNED_BODY_BYTES) {
            writeError(response, 413,
                    "REQUEST_TOO_LARGE", "Request body vượt quá giới hạn 1 MiB");
            return;
        }

        String path = request.getRequestURI();
        String query = request.getQueryString();
        Optional<CurrentUser> user = auth.verify(request.getMethod(), path, query, body,
                request.getHeader(InternalAuth.USER_ID_HEADER), request.getHeader(InternalAuth.ROLE_HEADER),
                request.getHeader(InternalAuth.TIMESTAMP_HEADER), request.getHeader(InternalAuth.NONCE_HEADER),
                request.getHeader(InternalAuth.SIGNATURE_HEADER));
        if (user.isEmpty()) {
            LOG.warn("internal_auth_rejected method={} path={}", request.getMethod(), path);
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED",
                    "Thiếu hoặc sai chữ ký nội bộ");
            return;
        }

        CachedBodyRequest wrapped = new CachedBodyRequest(request, body);
        wrapped.setAttribute(CurrentUser.REQUEST_ATTRIBUTE, user.get());
        chain.doFilter(wrapped, response);
    }

    private static void writeError(HttpServletResponse response, int status, String code, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"status\":" + status + ",\"code\":\"" + code
                + "\",\"message\":\"" + message + "\",\"correlationId\":\""
                + CorrelationIds.current() + "\"}");
    }

    private static final class CachedBodyRequest extends HttpServletRequestWrapper {

        private final byte[] body;

        private CachedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream input = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                private ReadListener readListener;
                private boolean allDataReadNotified;

                @Override
                public int read() throws IOException {
                    int value = input.read();
                    notifyAllDataRead();
                    return value;
                }

                @Override
                public boolean isFinished() {
                    return input.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    if (listener == null || readListener != null) {
                        throw new IllegalArgumentException("ReadListener không hợp lệ");
                    }
                    readListener = listener;
                    try {
                        if (isFinished()) {
                            notifyAllDataRead();
                        } else {
                            listener.onDataAvailable();
                        }
                    } catch (IOException e) {
                        listener.onError(e);
                    }
                }

                private void notifyAllDataRead() throws IOException {
                    if (isFinished() && readListener != null && !allDataReadNotified) {
                        allDataReadNotified = true;
                        readListener.onAllDataRead();
                    }
                }
            };
        }
    }
}
