package io.github.biglv666.webcommon.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * traceId 过滤器，仅在 {@code web-common.trace-id.enabled=true} 时注册。
 *
 * <p>注册顺序为高优先级（{@code HIGHEST_PRECEDENCE + 5}）：在链路追踪过滤器之后、
 * 业务过滤器之前执行，使 {@code ApiAuthFilter} 等前置过滤器也能拿到 traceId。
 * 使用方已接入链路追踪并写入 MDC 时，本过滤器读取到已有值后原样透传，既不覆盖也不清理；
 * 未接入链路追踪时优先复用入站请求头（默认 {@code X-Request-Id} → {@code X-Trace-Id}，
 * 仅接受 1-64 位安全字符），否则生成新 traceId，并在请求结束时清理 MDC
 * （防止容器线程池复用导致串号）。</p>
 *
 * <p>两种情况下都会按配置写响应头（默认 {@code X-Trace-Id}，配置为空串关闭），
 * 前端报障时可直接回传该值对上服务端日志；nginx 可使用 {@code $request_id} 透传
 * {@code X-Request-Id}，实现 nginx 访问日志与应用日志按同一 ID 关联。</p>
 */
public class TraceIdFilter extends OncePerRequestFilter {

    /** 默认入站 trace 请求头（按优先级）。 */
    public static final List<String> DEFAULT_INBOUND_HEADERS =
            List.of("X-Request-Id", "X-Trace-Id");

    private final String mdcKey;

    private final String responseHeader;

    private final List<String> inboundHeaders;

    /**
     * 兼容 0.5.0 的构造器：使用默认入站请求头（{@code X-Request-Id} / {@code X-Trace-Id}）。
     *
     * @param mdcKey         MDC key
     * @param responseHeader 响应头名，空白表示不写响应头
     */
    public TraceIdFilter(String mdcKey, String responseHeader) {
        this(mdcKey, responseHeader, DEFAULT_INBOUND_HEADERS);
    }

    /**
     * 构造 traceId 过滤器。
     *
     * @param mdcKey         MDC key
     * @param responseHeader 响应头名，空白表示不写响应头
     * @param inboundHeaders 入站 trace 请求头（按优先级，空白忽略；空列表表示不从请求头取）
     */
    public TraceIdFilter(String mdcKey, String responseHeader, List<String> inboundHeaders) {
        this.mdcKey = mdcKey;
        this.responseHeader = responseHeader;
        List<String> cleaned = new ArrayList<>();
        if (inboundHeaders != null) {
            for (String header : inboundHeaders) {
                if (header != null && !header.isBlank()) {
                    cleaned.add(header.trim());
                }
            }
        }
        this.inboundHeaders = List.copyOf(cleaned);
    }

    /**
     * 读取或生成 traceId，写响应头后放行请求；
     * 仅对自行生成的 traceId 清理 MDC，不触碰使用方链路追踪组件写入的值。
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String existing = TraceIds.current(mdcKey);
        boolean generated = existing == null;
        String traceId = generated ? resolveInbound(request) : existing;
        if (generated && traceId == null) {
            traceId = TraceIds.generate();
        }
        if (generated) {
            MDC.put(mdcKey, traceId);
        }
        if (responseHeader != null && !responseHeader.isBlank()) {
            response.setHeader(responseHeader, traceId);
        }
        try {
            filterChain.doFilter(request, response);
        } finally {
            if (generated) {
                MDC.remove(mdcKey);
            }
        }
    }

    /**
     * 按配置顺序选取第一个合法的入站 trace 请求头。
     */
    private String resolveInbound(HttpServletRequest request) {
        for (String header : inboundHeaders) {
            String value = request.getHeader(header);
            String normalized = TraceIds.normalizeInbound(value);
            if (normalized != null) {
                return normalized;
            }
        }
        return null;
    }
}
