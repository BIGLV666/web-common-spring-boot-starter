package io.github.biglv666.webcommon.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TraceIdFilter 单元测试：入站头透传、校验与防注入、MDC 生命周期、并发隔离。
 *
 * @author Web Common Team
 * @since 0.6.0
 */
class TraceIdFilterTest {

    private static final String MDC_KEY = "traceId";

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    private static MockHttpServletRequest request() {
        return new MockHttpServletRequest("GET", "/demo");
    }

    @Test
    void adoptsInboundRequestIdAndCleansMdcAfterRequest() throws Exception {
        TraceIdFilter filter = new TraceIdFilter(MDC_KEY, "X-Trace-Id");
        MockHttpServletRequest request = request();
        request.addHeader("X-Request-Id", "  req-abc-123  ");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> seenInChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> seenInChain.set(MDC.get(MDC_KEY)));

        assertEquals("req-abc-123", seenInChain.get());
        assertEquals("req-abc-123", response.getHeader("X-Trace-Id"));
        assertNull(MDC.get(MDC_KEY), "自生成的 traceId 必须在请求结束后清理");
    }

    @Test
    void fallsBackToSecondInboundHeaderWhenFirstInvalid() throws Exception {
        TraceIdFilter filter = new TraceIdFilter(MDC_KEY, "X-Trace-Id");
        MockHttpServletRequest request = request();
        request.addHeader("X-Request-Id", "bad id with spaces");
        request.addHeader("X-Trace-Id", "0123456789abcdef0123456789abcdef");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            assertEquals("0123456789abcdef0123456789abcdef", MDC.get(MDC_KEY));
        });

        assertEquals("0123456789abcdef0123456789abcdef", response.getHeader("X-Trace-Id"));
    }

    @Test
    void rejectsInjectionAndOversizedInboundValues() throws Exception {
        List<String> malicious = List.of(
                "abc\r\nX-Injected: 1",
                "abc def",
                "中文-trace",
                "a".repeat(65),
                "a".repeat(1024 * 1024),
                "",
                "   ");
        for (String value : malicious) {
            TraceIdFilter filter = new TraceIdFilter(MDC_KEY, "X-Trace-Id");
            MockHttpServletRequest request = request();
            request.addHeader("X-Request-Id", value);
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, (req, res) -> {
                String traceId = MDC.get(MDC_KEY);
                assertNotNull(traceId);
                assertTrue(traceId.matches("[0-9a-f]{32}"), "非法入站值应回退为 32 位 hex: " + traceId);
            });
            String header = response.getHeader("X-Trace-Id");
            assertNotNull(header);
            assertTrue(header.matches("[0-9a-f]{32}"));
            assertNotEquals(value.trim(), header);
        }
    }

    @Test
    void existingMdcTakesPrecedenceOverInboundHeaderAndIsNotCleared() throws Exception {
        MDC.put(MDC_KEY, "tracing-filter-value");
        TraceIdFilter filter = new TraceIdFilter(MDC_KEY, "X-Trace-Id");
        MockHttpServletRequest request = request();
        request.addHeader("X-Request-Id", "client-value");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            assertEquals("tracing-filter-value", MDC.get(MDC_KEY));
        });

        assertEquals("tracing-filter-value", response.getHeader("X-Trace-Id"));
        assertEquals("tracing-filter-value", MDC.get(MDC_KEY),
                "已有 MDC 的生命周期归链路追踪组件，不应被清理");
    }

    @Test
    void customInboundHeadersRespectPriorityAndBlankIsIgnored() throws Exception {
        TraceIdFilter filter = new TraceIdFilter(MDC_KEY, "X-Trace-Id",
                List.of(" ", "X-Correlation-Id", "X-Other-Id"));
        MockHttpServletRequest request = request();
        request.addHeader("X-Other-Id", "other-1");
        request.addHeader("X-Correlation-Id", "corr-1");
        request.addHeader("X-Request-Id", "should-ignore");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> assertEquals("corr-1", MDC.get(MDC_KEY)));
        assertEquals("corr-1", response.getHeader("X-Trace-Id"));
    }

    @Test
    void emptyInboundHeadersDisablesAdoption() throws Exception {
        TraceIdFilter filter = new TraceIdFilter(MDC_KEY, "X-Trace-Id", List.of());
        MockHttpServletRequest request = request();
        request.addHeader("X-Request-Id", "client-value");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> seen = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> seen.set(MDC.get(MDC_KEY)));

        assertNotNull(seen.get());
        assertTrue(seen.get().matches("[0-9a-f]{32}"));
    }

    @Test
    void blankResponseHeaderNameSkipsHeaderButStillSetsMdc() throws Exception {
        TraceIdFilter filter = new TraceIdFilter(MDC_KEY, "  ");
        MockHttpServletRequest request = request();
        request.addHeader("X-Request-Id", "req-1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> seen = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> seen.set(MDC.get(MDC_KEY)));

        assertEquals("req-1", seen.get());
        assertTrue(response.getHeaderNames().isEmpty());
    }

    @Test
    void concurrentRequestsNeverMixTraceIds() throws Exception {
        TraceIdFilter filter = new TraceIdFilter(MDC_KEY, "X-Trace-Id");
        int threads = 16;
        int iterations = 500;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger mismatches = new AtomicInteger();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        for (int t = 0; t < threads; t++) {
            final int threadId = t;
            pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < iterations; i++) {
                        String expected = "req-" + threadId + "-" + i;
                        MockHttpServletRequest request = request();
                        request.addHeader("X-Request-Id", expected);
                        MockHttpServletResponse response = new MockHttpServletResponse();
                        List<String> seen = new ArrayList<>(1);
                        filter.doFilter(request, response, (req, res) -> {
                            String actual = MDC.get(MDC_KEY);
                            seen.add(actual);
                            if (!expected.equals(actual) || !expected.equals(response.getHeader("X-Trace-Id"))) {
                                mismatches.incrementAndGet();
                            }
                        });
                        if (!expected.equals(seen.get(0))) {
                            mismatches.incrementAndGet();
                        }
                        if (MDC.get(MDC_KEY) != null) {
                            mismatches.incrementAndGet();
                        }
                    }
                } catch (Throwable e) {
                    failure.compareAndSet(null, e);
                }
            });
        }
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));
        assertNull(failure.get());
        assertEquals(0, mismatches.get());
    }
}
