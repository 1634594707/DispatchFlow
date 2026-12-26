package com.fsd.admin.service.impl;

import com.fsd.admin.dto.AdminWebhookUpsertRequest;
import com.fsd.admin.service.IntegrationAdminService;
import com.fsd.admin.vo.AdminExternalApiKeyResponse;
import com.fsd.admin.vo.AdminWebhookDeliveryLogResponse;
import com.fsd.admin.vo.AdminWebhookResponse;
import com.fsd.dispatch.service.IntegrationManagementService;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class IntegrationAdminServiceImpl implements IntegrationAdminService {

    private final IntegrationManagementService integrationManagementService;

    public IntegrationAdminServiceImpl(IntegrationManagementService integrationManagementService) {
        this.integrationManagementService = integrationManagementService;
    }

    @Override
    public List<AdminWebhookResponse> listWebhooks() {
        return integrationManagementService.listWebhooks().stream()
                .map(this::toWebhook)
                .toList();
    }

    @Override
    public AdminWebhookResponse saveWebhook(AdminWebhookUpsertRequest request) {
        IntegrationManagementService.WebhookCommand command =
                new IntegrationManagementService.WebhookCommand(
                        request.getId(),
                        request.getName(),
                        request.getCallbackUrl(),
                        request.getSecretToken(),
                        request.getEventTypes(),
                        request.getEnabled());
        return toWebhook(integrationManagementService.saveWebhook(command));
    }

    @Override
    public void deleteWebhook(Long id) {
        integrationManagementService.deleteWebhook(id);
    }

    @Override
    public List<AdminExternalApiKeyResponse> listApiKeys() {
        return integrationManagementService.listApiKeys().stream()
                .map(this::toApiKey)
                .toList();
    }

    @Override
    public AdminExternalApiKeyResponse createApiKey(String keyName, Integer rateLimitPerMinute) {
        return toApiKey(integrationManagementService.createApiKey(keyName, rateLimitPerMinute));
    }

    @Override
    public List<AdminWebhookDeliveryLogResponse> listDeliveryLogs(Long subscriptionId, int limit) {
        return integrationManagementService.listDeliveryLogs(subscriptionId, limit).stream()
                .map(this::toDeliveryLog)
                .toList();
    }

    @Override
    public void disableApiKey(Long id) {
        integrationManagementService.disableApiKey(id);
    }

    private AdminWebhookResponse toWebhook(IntegrationManagementService.WebhookView entity) {
        return AdminWebhookResponse.builder()
                .id(entity.id())
                .name(entity.name())
                .callbackUrl(entity.callbackUrl())
                .eventTypes(entity.eventTypes())
                .enabled(entity.enabled())
                .failureCount(entity.failureCount())
                .lastDeliveryAt(entity.lastDeliveryAt())
                .build();
    }

    private AdminExternalApiKeyResponse toApiKey(IntegrationManagementService.ApiKeyView entity) {
        return AdminExternalApiKeyResponse.builder()
                .id(entity.id())
                .keyName(entity.keyName())
                .apiKey(entity.apiKey())
                .status(entity.status())
                .rateLimitPerMinute(entity.rateLimitPerMinute())
                .totalCalls(entity.totalCalls())
                .rateLimitHits(entity.rateLimitHits())
                .lastUsedAt(entity.lastUsedAt())
                .build();
    }

    private AdminWebhookDeliveryLogResponse toDeliveryLog(
            IntegrationManagementService.DeliveryLogView entity) {
        return AdminWebhookDeliveryLogResponse.builder()
                .id(entity.id())
                .subscriptionId(entity.subscriptionId())
                .eventType(entity.eventType())
                .businessKey(entity.businessKey())
                .httpStatus(entity.httpStatus())
                .success(entity.success())
                .attemptNo(entity.attemptNo())
                .payloadSummary(entity.payloadSummary())
                .errorMessage(entity.errorMessage())
                .deliveredAt(entity.deliveredAt())
                .build();
    }
}
