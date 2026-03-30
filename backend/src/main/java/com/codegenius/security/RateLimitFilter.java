package com.codegenius.security;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * API 速率限制过滤器
 * <p>
 * 使用 Bucket4j 令牌桶算法对每个客户端 IP 进行请求频率限制，
 * 防止恶意调用消耗 API 配额。
 * </p>
 */
@Component
public class RateLimitFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final Map<String, Bucket> bucketCache = new ConcurrentHashMap<>();

    @Value("${rate-limit.requests-per-minute:120}")
    private int requestsPerMinute;

    @Value("${rate-limit.task-status-requests-per-minute:60}")
    private int taskStatusRequestsPerMinute;

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest httpRequest = (HttpServletRequest) request;
        String path = httpRequest.getRequestURI();

        // 只对 API 接口进行速率限制，排除静态资源和文档
        if (!path.startsWith("/api/")) {
            chain.doFilter(request, response);
            return;
        }

        String clientIp = getClientIp(httpRequest);
        
        // 对任务状态查询接口使用更宽松的限制
        int currentLimit = isTaskStatusRequest(path) ? taskStatusRequestsPerMinute : requestsPerMinute;
        Bucket bucket = getBucketForClient(clientIp, currentLimit);

        if (bucket.tryConsume(1)) {
            chain.doFilter(request, response);
        } else {
            log.warn("速率限制触发：IP={}, path={}, limit={}", clientIp, path, currentLimit);
            HttpServletResponse httpResponse = (HttpServletResponse) response;
            httpResponse.setStatus(429);
            httpResponse.setContentType("application/json;charset=UTF-8");
            httpResponse.getWriter().write("{\"error\":\"请求过于频繁，请稍后再试\",\"retryAfterSeconds\":60}");
        }
    }

    private Bucket getBucketForClient(String clientIp, int limit) {
        String key = clientIp + ":" + limit;
        return bucketCache.computeIfAbsent(key, k -> createBucket(limit));
    }

    private Bucket createBucket(int limit) {
        Bandwidth bandwidth = Bandwidth.builder()
                .capacity(limit)
                .refillGreedy(limit, Duration.ofMinutes(1))
                .build();
        return Bucket.builder().addLimit(bandwidth).build();
    }

    private boolean isTaskStatusRequest(String path) {
        return path.matches("/api/task/[a-zA-Z0-9]+");
    }

    private String getClientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isEmpty()) {
            return xff.split(",")[0].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isEmpty()) {
            return realIp;
        }
        return request.getRemoteAddr();
    }
}
