package io.github.biglv666.webcommon.web;

import org.slf4j.MDC;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * traceId 读取与生成的内部工具。
 *
 * <p>traceId 的唯一来源是 MDC（key 由 {@code web-common.trace-id.mdc-key} 配置，
 * 默认 {@code traceId}，与 Micrometer Tracing / Spring Cloud 的默认 MDC key 一致）：
 * 使用方接入链路追踪时无需任何适配，本 starter 直接复用其写入 MDC 的 traceId；
 * 未接入链路追踪时由 {@link TraceIdFilter} 优先复用入站请求头（{@code X-Request-Id} /
 * {@code X-Trace-Id}，可配置），否则生成新值。</p>
 *
 * <p>MDC 为线程局部变量，Servlet 异步请求（Callable/DeferredResult 等）在
 * 独立工作线程上完成处理，starter 不做跨线程传递——已接入链路追踪的使用方
 * 由其自身的上下文传播机制保证，未接入的使用方在异步端点上将拿不到 traceId。</p>
 */
public final class TraceIds {

    /** 入站 trace 头允许的最大原始长度（超长直接忽略，避免大字符串扫描）。 */
    private static final int MAX_RAW_LENGTH = 128;

    /** 合法 traceId：1-64 位字母、数字、点、下划线、冒号、连字符（防日志注入/控制字符）。 */
    private static final Pattern VALID_TRACE_ID = Pattern.compile("[A-Za-z0-9._:-]{1,64}");

    private TraceIds() {
    }

    /**
     * 校验并规范化入站 trace 头候选值。
     *
     * <p>规则：先拒绝超长原始值（&gt; {@value #MAX_RAW_LENGTH} 字符），trim 后要求
     * 1-64 位且仅含 {@code [A-Za-z0-9._:-]}；不合法返回 null（调用方回退生成新 traceId）。
     * 允许点/冒号/下划线/连字符以兼容 W3C trace-id、UUID 与常见网关请求 ID。</p>
     *
     * @param raw 原始请求头值（可能为 null/空白/超长/含换行）
     * @return 规范化后的 traceId；不合法返回 null
     */
    public static String normalizeInbound(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > MAX_RAW_LENGTH) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || !VALID_TRACE_ID.matcher(trimmed).matches()) {
            return null;
        }
        return trimmed;
    }

    /**
     * 读取当前线程 MDC 中的 traceId。
     *
     * @param mdcKey MDC key，空白视为未配置，返回 null
     * @return 当前 traceId；不存在或为空白时返回 null
     */
    public static String current(String mdcKey) {
        if (mdcKey == null || mdcKey.isBlank()) {
            return null;
        }
        String value = MDC.get(mdcKey);
        return value == null || value.isBlank() ? null : value;
    }

    /**
     * 生成新的 traceId：32 位小写十六进制（UUID 去连字符），长度对日志列宽友好。
     *
     * @return 生成的 traceId
     */
    public static String generate() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
