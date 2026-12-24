package io.github.biglv666.webcommon.web;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TraceIdFilter 压力测试（手动触发：{@code -Dstress=true}）。
 *
 * <p>16 线程 × 50,000 次请求，验证入站头透传、MDC 隔离与清理在长时间高并发下稳定，
 * 不出现串号/上下文残留；同时验证 1MB 超长入站头被快速拒绝。</p>
 *
 * @author Web Common Team
 * @since 0.6.0
 */
class TraceIdFilterStressTest {

    @Test
    void highConcurrencyTracePropagationHasNoLeaks() throws Exception {
        Assumptions.assumeTrue("true".equals(System.getProperty("stress")),
                "手动压测：-Dstress=true 触发");
        TraceIdFilter filter = new TraceIdFilter("traceId", "X-Trace-Id");
        int threads = 16;
        int iterations = 50_000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger mismatches = new AtomicInteger();
        AtomicReference<Throwable> failure = new AtomicReference<>();

        long t0 = System.nanoTime();
        for (int t = 0; t < threads; t++) {
            final int threadId = t;
            pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < iterations; i++) {
                        String expected = "stress-" + threadId + "-" + i;
                        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/s");
                        request.addHeader("X-Request-Id", expected);
                        MockHttpServletResponse response = new MockHttpServletResponse();
                        filter.doFilter(request, response, (req, res) -> {
                            String actual = MDC.get("traceId");
                            if (!expected.equals(actual) || !expected.equals(response.getHeader("X-Trace-Id"))) {
                                mismatches.incrementAndGet();
                            }
                        });
                        if (MDC.get("traceId") != null) {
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
        assertTrue(pool.awaitTermination(120, TimeUnit.SECONDS));
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
        double total = (double) threads * iterations;
        System.out.printf("[TraceId 压测] %.0f 次请求, 耗时 %d ms, 吞吐 %.0f req/s, 串号/残留 %d%n",
                total, elapsedMs, total / (elapsedMs / 1000.0), mismatches.get());
        assertNull(failure.get());
        assertEquals(0, mismatches.get());
        assertNull(MDC.get("traceId"));
    }

    @Test
    void oversizedInboundHeaderIsRejectedQuickly() throws Exception {
        Assumptions.assumeTrue("true".equals(System.getProperty("stress")),
                "手动压测：-Dstress=true 触发");
        TraceIdFilter filter = new TraceIdFilter("traceId", "X-Trace-Id");
        String huge = "a".repeat(1024 * 1024);
        long t0 = System.nanoTime();
        for (int i = 0; i < 1_000; i++) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/s");
            request.addHeader("X-Request-Id", huge);
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, (req, res) -> {
                String id = MDC.get("traceId");
                assertTrue(id.matches("[0-9a-f]{32}"));
                assertTrue(response.getHeader("X-Trace-Id").matches("[0-9a-f]{32}"));
            });
        }
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
        System.out.printf("[TraceId 压测] 1MB 入站头 × 1000 次，耗时 %d ms%n", elapsedMs);
        assertTrue(elapsedMs < 10_000, "超长头不应导致正则扫描或性能退化");
    }
}
