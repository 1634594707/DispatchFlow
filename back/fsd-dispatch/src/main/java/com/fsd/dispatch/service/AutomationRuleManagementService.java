package com.fsd.dispatch.service;

import java.time.LocalDateTime;
import java.util.List;

public interface AutomationRuleManagementService {

    List<RuleView> listAutomationRules(Long parkId);

    RuleView createAutomationRule(RuleCommand command, String operator);

    RuleView updateAutomationRule(Long ruleId, RuleCommand command, String operator);

    void deleteAutomationRule(Long ruleId, String operator);

    RuleView toggleAutomationRule(Long ruleId, String operator);

    List<AuditView> listAutomationRuleAudit(Long ruleId);

    record RuleCommand(Long parkId, String ruleName, String conditionType, String conditionValue,
                       String actionType, String actionParamsJson, Boolean enabled) {}

    record RuleView(Long id, Long parkId, String ruleName, String conditionType, String conditionValue,
                    String actionType, String actionParamsJson, boolean enabled, LocalDateTime updatedAt) {}

    record AuditView(Long id, Long ruleId, String action, String operator, String detail, LocalDateTime createdAt) {}
}
