package com.hospital.common.autoconfigure;

import com.hospital.common.error.GlobalExceptionHandler;
import com.hospital.common.http.RemoteCallerFactory;
import com.hospital.common.security.InternalAuth;
import com.hospital.common.web.CorrelationIdFilter;
import com.hospital.common.web.FaultInjectionFilter;
import com.hospital.common.web.InternalAuthFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.client.RestClient;

/** Correlation ID filter, xử lý lỗi thống nhất, fault injection và RemoteCallerFactory cho service servlet. */
@AutoConfiguration(after = RestClientAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ObservabilityWebAutoConfiguration {

    @Bean
    public FilterRegistrationBean<CorrelationIdFilter> correlationIdFilter() {
        FilterRegistrationBean<CorrelationIdFilter> registration = new FilterRegistrationBean<>(
                new CorrelationIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    /** Fail-closed: thiếu INTERNAL_AUTH_SECRET thì service không khởi động. */
    @Bean
    @ConditionalOnMissingBean
    public InternalAuth internalAuth(@Value("${app.security.internal-secret}") String secret) {
        return new InternalAuth(secret);
    }

    @Bean
    public FilterRegistrationBean<InternalAuthFilter> internalAuthFilter(InternalAuth internalAuth) {
        FilterRegistrationBean<InternalAuthFilter> registration = new FilterRegistrationBean<>(
                new InternalAuthFilter(internalAuth));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 5);
        return registration;
    }

    @Bean
    @ConditionalOnProperty(name = "app.fault.enabled", havingValue = "true")
    public FilterRegistrationBean<FaultInjectionFilter> faultInjectionFilter(
            @Value("${app.fault.error-rate:0.0}") double errorRate,
            @Value("${app.fault.delay-ms:0}") long delayMs) {
        FilterRegistrationBean<FaultInjectionFilter> registration = new FilterRegistrationBean<>(
                new FaultInjectionFilter(errorRate, delayMs));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }

    @Bean
    @ConditionalOnMissingBean
    public GlobalExceptionHandler globalExceptionHandler() {
        return new GlobalExceptionHandler();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(RestClient.class)
    static class RemoteCallerConfiguration {

        @Bean
        @ConditionalOnMissingBean
        RemoteCallerFactory remoteCallerFactory(RestClient.Builder builder,
                                                @Value("${app.http.connect-timeout-ms:2000}") int connectTimeoutMs,
                                                @Value("${app.http.read-timeout-ms:3000}") int readTimeoutMs,
                                                @Value("${app.http.max-attempts:3}") int maxAttempts,
                                                @Value("${app.http.initial-backoff-ms:200}") long backoffMs,
                                                InternalAuth internalAuth) {
            return new RemoteCallerFactory(builder, connectTimeoutMs, readTimeoutMs, maxAttempts, backoffMs,
                    internalAuth);
        }
    }
}
