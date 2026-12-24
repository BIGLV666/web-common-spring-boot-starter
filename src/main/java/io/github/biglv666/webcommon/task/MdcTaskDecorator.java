package io.github.biglv666.webcommon.task;

import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

import java.util.HashMap;
import java.util.Map;

/**
 * MDC 上下文传播的 {@link TaskDecorator} —— 用于 {@code ThreadPoolTaskExecutor} /
 * {@code ThreadPoolTaskScheduler} 等 Spring 线程池，让异步任务日志继承提交线程的
 * {@code traceId} 等 MDC 字段，并在任务结束后恢复执行线程原有上下文。
 *
 * <h3>使用方式</h3>
 * <pre>{@code
 * @Bean
 * public ThreadPoolTaskExecutor executor() {
 *     ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
 *     executor.setTaskDecorator(new MdcTaskDecorator());
 *     return executor;
 * }
 * }</pre>
 *
 * <h3>行为说明</h3>
 * <ul>
 *   <li>在 {@link #decorate(Runnable)} 被调用（即任务提交）时抓取 MDC 快照；</li>
 *   <li>任务执行前恢复快照，执行后恢复执行线程原来的 MDC（原先为空则清空），
 *       避免线程池复用导致上下文串号；</li>
 *   <li>任务抛异常时同样恢复（finally）；</li>
 *   <li>仅传播 MDC，不传播 RequestContextHolder / ThreadLocal；长生命周期任务会保留
 *       提交时刻的 traceId，如需新 trace 请在任务内部显式设置。</li>
 * </ul>
 *
 * @author Web Common Team
 * @since 0.6.0
 */
public class MdcTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable runnable) {
        Map<String, String> captured = copyMdc();
        return () -> {
            Map<String, String> previous = copyMdc();
            try {
                restore(captured);
                runnable.run();
            } finally {
                restore(previous);
            }
        };
    }

    /**
     * 抓取当前线程 MDC 的独立副本；为空时返回 null。
     */
    static Map<String, String> copyMdc() {
        Map<String, String> current = MDC.getCopyOfContextMap();
        return current == null || current.isEmpty() ? null : new HashMap<>(current);
    }

    /**
     * 把 MDC 设置为给定快照；快照为空时清空 MDC。
     */
    static void restore(Map<String, String> context) {
        if (context == null || context.isEmpty()) {
            MDC.clear();
        } else {
            MDC.setContextMap(new HashMap<>(context));
        }
    }
}
