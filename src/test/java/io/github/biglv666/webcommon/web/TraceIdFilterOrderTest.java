package io.github.biglv666.webcommon.web;

import io.github.biglv666.webcommon.config.WebCommonAutoConfiguration;
import io.github.biglv666.webcommon.config.WebCommonProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * TraceIdFilter 注册顺序测试：必须早于业务过滤器运行（顺序为
 * HIGHEST_PRECEDENCE + 5），使 ApiAuthFilter 等前置过滤器的日志也带 traceId。
 *
 * @author Web Common Team
 * @since 0.6.0
 */
class TraceIdFilterOrderTest {

    @Test
    void traceIdFilterIsRegisteredBeforeBusinessFilters() {
        WebCommonAutoConfiguration configuration = new WebCommonAutoConfiguration();
        WebCommonProperties properties = new WebCommonProperties();
        properties.getTraceId().setEnabled(true);

        FilterRegistrationBean<TraceIdFilter> registration = configuration.traceIdFilter(properties);

        assertEquals(Ordered.HIGHEST_PRECEDENCE + 5, registration.getOrder());
    }
}
