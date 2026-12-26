package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.common.exception.BusinessException;
import com.fsd.common.security.FieldEncryptionService;
import com.fsd.dispatch.entity.ExternalApiKeyEntity;
import com.fsd.dispatch.entity.WebhookDeliveryLogEntity;
import com.fsd.dispatch.entity.WebhookSubscriptionEntity;
import com.fsd.dispatch.mapper.ExternalApiKeyMapper;
import com.fsd.dispatch.mapper.WebhookDeliveryLogMapper;
import com.fsd.dispatch.mapper.WebhookSubscriptionMapper;
import com.fsd.dispatch.service.IntegrationManagementService;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IntegrationManagementServiceImpl implements IntegrationManagementService {

    private final WebhookSubscriptionMapper webhookMapper;
    private final ExternalApiKeyMapper apiKeyMapper;
    private final WebhookDeliveryLogMapper deliveryLogMapper;
    private final FieldEncryptionService fieldEncryptionService;

    public IntegrationManagementServiceImpl(WebhookSubscriptionMapper webhookMapper,
                                            ExternalApiKeyMapper apiKeyMapper,
                                            WebhookDeliveryLogMapper deliveryLogMapper,
                                            FieldEncryptionService fieldEncryptionService) {
        this.webhookMapper = webhookMapper;
        this.apiKeyMapper = apiKeyMapper;
        this.deliveryLogMapper = deliveryLogMapper;
        this.fieldEncryptionService = fieldEncryptionService;
    }

    @Override
    public List<WebhookView> listWebhooks() {
        return webhookMapper.selectList(new LambdaQueryWrapper<WebhookSubscriptionEntity>()
                        .eq(WebhookSubscriptionEntity::getDeleted, 0)
                        .orderByDesc(WebhookSubscriptionEntity::getId))
                .stream()
                .map(this::toWebhook)
                .toList();
    }

    @Override
    @Transactional
    public WebhookView saveWebhook(WebhookCommand command) {
        WebhookSubscriptionEntity entity;
        if (command.id() != null) {
            entity = webhookMapper.selectById(command.id());
            if (entity == null || entity.getDeleted() != null && entity.getDeleted() != 0) {
                throw new BusinessException("WEBHOOK_NOT_FOUND", "Webhook 不存在");
            }
        } else {
            entity = new WebhookSubscriptionEntity();
            entity.setDeleted(0);
            entity.setFailureCount(0);
        }
        entity.setName(command.name());
        entity.setCallbackUrl(command.callbackUrl());
        entity.setSecretToken(fieldEncryptionService.encrypt(command.secretToken()));
        entity.setEventTypes(command.eventTypes());
        entity.setEnabled(Boolean.FALSE.equals(command.enabled()) ? 0 : 1);
        if (command.id() == null) {
            webhookMapper.insert(entity);
        } else {
            webhookMapper.updateById(entity);
        }
        return toWebhook(entity);
    }

    @Override
    public void deleteWebhook(Long id) {
        WebhookSubscriptionEntity entity = webhookMapper.selectById(id);
        if (entity != null) {
            entity.setDeleted(1);
            webhookMapper.updateById(entity);
        }
    }

    @Override
    public List<ApiKeyView> listApiKeys() {
        return apiKeyMapper.selectList(new LambdaQueryWrapper<ExternalApiKeyEntity>()
                        .eq(ExternalApiKeyEntity::getDeleted, 0)
                        .orderByDesc(ExternalApiKeyEntity::getId))
                .stream()
                .map(this::toApiKey)
                .toList();
    }

    @Override
    @Transactional
    public ApiKeyView createApiKey(String keyName, Integer rateLimitPerMinute) {
        ExternalApiKeyEntity entity = new ExternalApiKeyEntity();
        entity.setKeyName(keyName);
        entity.setApiKey("fsd_" + UUID.randomUUID().toString().replace("-", ""));
        entity.setStatus("ACTIVE");
        entity.setRateLimitPerMinute(Objects.requireNonNullElse(rateLimitPerMinute, 120));
        entity.setTotalCalls(0L);
        entity.setDeleted(0);
        apiKeyMapper.insert(entity);
        return toApiKey(entity);
    }

    @Override
    public List<DeliveryLogView> listDeliveryLogs(Long subscriptionId, int limit) {
        int capped = Math.min(Math.max(limit, 1), 200);
        Page<WebhookDeliveryLogEntity> page = new Page<>(1, capped);
        return deliveryLogMapper.selectPage(page, new LambdaQueryWrapper<WebhookDeliveryLogEntity>()
                        .eq(WebhookDeliveryLogEntity::getSubscriptionId, subscriptionId)
                        .orderByDesc(WebhookDeliveryLogEntity::getDeliveredAt))
                .getRecords()
                .stream()
                .map(this::toDeliveryLog)
                .toList();
    }

    @Override
    public void disableApiKey(Long id) {
        ExternalApiKeyEntity entity = apiKeyMapper.selectById(id);
        if (entity != null) {
            entity.setStatus("DISABLED");
            apiKeyMapper.updateById(entity);
        }
    }

    private WebhookView toWebhook(WebhookSubscriptionEntity entity) {
        return new WebhookView(
                entity.getId(),
                entity.getName(),
                entity.getCallbackUrl(),
                entity.getEventTypes(),
                entity.getEnabled() != null && entity.getEnabled() == 1,
                entity.getFailureCount(),
                entity.getLastDeliveryAt());
    }

    private ApiKeyView toApiKey(ExternalApiKeyEntity entity) {
        return new ApiKeyView(
                entity.getId(),
                entity.getKeyName(),
                maskApiKey(entity.getApiKey()),
                entity.getStatus(),
                entity.getRateLimitPerMinute(),
                entity.getTotalCalls(),
                entity.getRateLimitHits(),
                entity.getLastUsedAt());
    }

    private String maskApiKey(String apiKey) {
        if (apiKey == null || apiKey.length() <= 8) {
            return "****";
        }
        return apiKey.substring(0, 4) + "****" + apiKey.substring(apiKey.length() - 4);
    }

    private DeliveryLogView toDeliveryLog(WebhookDeliveryLogEntity entity) {
        return new DeliveryLogView(
                entity.getId(),
                entity.getSubscriptionId(),
                entity.getEventType(),
                entity.getBusinessKey(),
                entity.getHttpStatus(),
                entity.getSuccess() != null && entity.getSuccess() == 1,
                entity.getAttemptNo(),
                entity.getPayloadSummary(),
                entity.getErrorMessage(),
                entity.getDeliveredAt());
    }
}
