package com.fsd.dispatch.service;

import java.time.LocalDateTime;
import java.util.List;

public interface IntegrationManagementService {

    List<WebhookView> listWebhooks();

    WebhookView saveWebhook(WebhookCommand command);

    void deleteWebhook(Long id);

    List<ApiKeyView> listApiKeys();

    ApiKeyView createApiKey(String keyName, Integer rateLimitPerMinute);

    void disableApiKey(Long id);

    List<DeliveryLogView> listDeliveryLogs(Long subscriptionId, int limit);

    record WebhookCommand(Long id,
                          String name,
                          String callbackUrl,
                          String secretToken,
                          String eventTypes,
                          Boolean enabled) {
    }

    record WebhookView(Long id,
                       String name,
                       String callbackUrl,
                       String eventTypes,
                       boolean enabled,
                       Integer failureCount,
                       LocalDateTime lastDeliveryAt) {
    }

    record ApiKeyView(Long id,
                      String keyName,
                      String apiKey,
                      String status,
                      Integer rateLimitPerMinute,
                      Long totalCalls,
                      Long rateLimitHits,
                      LocalDateTime lastUsedAt) {
    }

    record DeliveryLogView(Long id,
                           Long subscriptionId,
                           String eventType,
                           String businessKey,
                           Integer httpStatus,
                           boolean success,
                           Integer attemptNo,
                           String payloadSummary,
                           String errorMessage,
                           LocalDateTime deliveredAt) {
    }
}
