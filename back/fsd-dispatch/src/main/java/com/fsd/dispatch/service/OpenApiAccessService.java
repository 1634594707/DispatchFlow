package com.fsd.dispatch.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.ExternalApiKeyEntity;
import com.fsd.dispatch.mapper.ExternalApiKeyMapper;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;

@Service
public class OpenApiAccessService {

    public record Identity(Long id, String name) {}

    private final ExternalApiKeyMapper apiKeyMapper;
    // TODO(B007): single-instance rate limiter — counters live in this JVM only.
    // Multi-instance deployments must migrate to Redis (e.g. INCR + EXPIRE or Lua sliding window)
    // so rate-limit state is shared across nodes.
    private final Map<String, RateWindow> rateWindows = new ConcurrentHashMap<>();

    public OpenApiAccessService(ExternalApiKeyMapper apiKeyMapper) {
        this.apiKeyMapper = apiKeyMapper;
    }

    public Identity authenticate(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new BusinessException("OPEN_API_KEY_REQUIRED", "缺少 API Key (请通过 X-Api-Key 请求头传递)");
        }
        ExternalApiKeyEntity entity = apiKeyMapper.selectOne(new LambdaQueryWrapper<ExternalApiKeyEntity>()
                .eq(ExternalApiKeyEntity::getApiKey, apiKey)
                .eq(ExternalApiKeyEntity::getDeleted, 0)
                .eq(ExternalApiKeyEntity::getStatus, "ACTIVE"));
        if (entity == null) {
            throw new BusinessException("OPEN_API_KEY_INVALID", "API Key 无效");
        }
        checkRateLimit(entity);
        // 同一密钥每分钟至多记录一次使用，条件更新避免并发请求回写旧凭证状态。
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime cutoff = now.minusMinutes(1);
        if (entity.getLastUsedAt() == null || !entity.getLastUsedAt().isAfter(cutoff)) {
            apiKeyMapper.update(null, new LambdaUpdateWrapper<ExternalApiKeyEntity>()
                    .eq(ExternalApiKeyEntity::getId, entity.getId())
                    .and(query -> query.isNull(ExternalApiKeyEntity::getLastUsedAt)
                            .or().le(ExternalApiKeyEntity::getLastUsedAt, cutoff))
                    .setSql("total_calls = COALESCE(total_calls, 0) + 1")
                    .set(ExternalApiKeyEntity::getLastUsedAt, now));
        }
        return new Identity(entity.getId(), entity.getKeyName());
    }

    private void checkRateLimit(ExternalApiKeyEntity entity) {
        int limit = entity.getRateLimitPerMinute() == null ? 120 : entity.getRateLimitPerMinute();
        long minute = System.currentTimeMillis() / 60_000L;
        String key = entity.getId() + ":" + minute;
        // Atomic create-or-reuse via compute: avoids the computeIfAbsent + put race
        // and guarantees a consistent window across concurrent threads.
        RateWindow window = rateWindows.compute(key, (k, existing) ->
                (existing != null && existing.minute == minute) ? existing : new RateWindow(minute));
        if (window.count.incrementAndGet() > limit) {
            apiKeyMapper.update(null, new LambdaUpdateWrapper<ExternalApiKeyEntity>()
                    .eq(ExternalApiKeyEntity::getId, entity.getId())
                    .setSql("rate_limit_hits = COALESCE(rate_limit_hits, 0) + 1"));
            throw new BusinessException("OPEN_API_RATE_LIMIT", "API 调用超过限流");
        }
        cleanupExpiredWindows(minute);
    }

    private void cleanupExpiredWindows(long currentMinute) {
        // Bound memory: drop windows whose minute has rolled over. Only runs when the map
        // has accumulated enough stale entries to justify the sweep.
        if (rateWindows.size() < 128) {
            return;
        }
        rateWindows.entrySet().removeIf(entry -> entry.getValue().minute < currentMinute);
    }

    private static class RateWindow {
        private final long minute;
        private final AtomicInteger count = new AtomicInteger(0);

        private RateWindow(long minute) {
            this.minute = minute;
        }
    }
}
