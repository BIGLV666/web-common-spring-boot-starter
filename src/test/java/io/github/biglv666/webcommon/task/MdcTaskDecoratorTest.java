package io.github.biglv666.webcommon.task;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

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
 * MdcTaskDecorator 测试：MDC 跨线程传播、执行线程上下文恢复、异常路径与并发隔离。
 *
 * @author Web Common Team
 * @since 0.6.0
 */
class MdcTaskDecoratorTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void propagatesCapturedMdcAndRestoresWorkerContext() {
        MdcTaskDecorator decorator = new MdcTaskDecorator();
        MDC.put("traceId", "task-trace-1");
        MDC.put("userId", "42");
        AtomicReference<String> seenTrace = new AtomicReference<>();
        AtomicReference<String> seenUser = new AtomicReference<>();
        Runnable decorated = decorator.decorate(() -> {
            seenTrace.set(MDC.get("traceId"));
            seenUser.set(MDC.get("userId"));
            MDC.put("inside", "modified");
        });

        MDC.clear();
        MDC.put("traceId", "worker-existing");
        decorated.run();

        assertEquals("task-trace-1", seenTrace.get());
        assertEquals("42", seenUser.get());
        assertEquals("worker-existing", MDC.get("traceId"), "执行线程原有上下文应恢复");
        assertNull(MDC.get("userId"));
        assertNull(MDC.get("inside"));
    }

    @Test
    void restoresMdcEvenWhenTaskThrows() {
        MdcTaskDecorator decorator = new MdcTaskDecorator();
        MDC.put("traceId", "throw-trace");
        Runnable decorated = decorator.decorate(() -> {
            assertEquals("throw-trace", MDC.get("traceId"));
            throw new IllegalStateException("boom");
        });
        MDC.clear();
        MDC.put("traceId", "worker-keep");

        try {
            decorated.run();
        } catch (IllegalStateException expected) {
            // 预期
        }

        assertEquals("worker-keep", MDC.get("traceId"));
    }

    @Test
    void clearsWorkerMdcWhenSubmissionHadNoContext() {
        MdcTaskDecorator decorator = new MdcTaskDecorator();
        MDC.clear();
        AtomicReference<String> seen = new AtomicReference<>("unset");
        Runnable decorated = decorator.decorate(() -> seen.set(MDC.get("traceId")));

        MDC.put("traceId", "worker-stale");
        decorated.run();

        assertNull(seen.get());
        assertEquals("worker-stale", MDC.get("traceId"), "任务结束后应恢复执行线程原上下文");
    }

    @Test
    void concurrentTasksKeepIndependentTraceIds() throws Exception {
        MdcTaskDecorator decorator = new MdcTaskDecorator();
        int threads = 16;
        int tasksPerThread = 300;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger mismatches = new AtomicInteger();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        for (int t = 0; t < threads; t++) {
            final int threadId = t;
            pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < tasksPerThread; i++) {
                        String expected = "trace-" + threadId + "-" + i;
                        MDC.put("traceId", expected);
                        Runnable decorated = decorator.decorate(() -> {
                            String actual = MDC.get("traceId");
                            if (!expected.equals(actual)) {
                                mismatches.incrementAndGet();
                            }
                        });
                        MDC.remove("traceId");
                        decorated.run();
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
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));
        assertNull(failure.get());
        assertEquals(0, mismatches.get());
    }
}
