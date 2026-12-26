package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.DispatchAutomationRuleAuditEntity;
import com.fsd.dispatch.entity.DispatchAutomationRuleEntity;
import com.fsd.dispatch.mapper.DispatchAutomationRuleAuditMapper;
import com.fsd.dispatch.mapper.DispatchAutomationRuleMapper;
import com.fsd.dispatch.service.AutomationRuleManagementService;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AutomationRuleManagementServiceImpl implements AutomationRuleManagementService {

    private final DispatchAutomationRuleMapper automationRuleMapper;
    private final DispatchAutomationRuleAuditMapper automationRuleAuditMapper;

    public AutomationRuleManagementServiceImpl(DispatchAutomationRuleMapper automationRuleMapper,
                                               DispatchAutomationRuleAuditMapper automationRuleAuditMapper) {
        this.automationRuleMapper = automationRuleMapper;
        this.automationRuleAuditMapper = automationRuleAuditMapper;
    }

    @Override
    public List<RuleView> listAutomationRules(Long parkId) {
        LambdaQueryWrapper<DispatchAutomationRuleEntity> wrapper = new LambdaQueryWrapper<DispatchAutomationRuleEntity>()
                .eq(DispatchAutomationRuleEntity::getDeleted, 0)
                .orderByDesc(DispatchAutomationRuleEntity::getUpdatedAt);
        if (parkId != null) {
            wrapper.eq(DispatchAutomationRuleEntity::getParkId, parkId);
        }
        return automationRuleMapper.selectList(wrapper).stream().map(this::toRuleView).toList();
    }

    @Override
    @Transactional
    public RuleView createAutomationRule(RuleCommand command, String operator) {
        DispatchAutomationRuleEntity rule = new DispatchAutomationRuleEntity();
        applyRuleFields(rule, command);
        rule.setEnabled(Boolean.FALSE.equals(command.enabled()) ? 0 : 1);
        rule.setDeleted(0);
        automationRuleMapper.insert(rule);
        auditRule(rule.getId(), "CREATE", operator, "Created rule " + rule.getRuleName());
        return toRuleView(rule);
    }

    @Override
    @Transactional
    public RuleView updateAutomationRule(Long ruleId, RuleCommand command, String operator) {
        DispatchAutomationRuleEntity rule = requireRule(ruleId);
        applyRuleFields(rule, command);
        if (command.enabled() != null) {
            rule.setEnabled(Boolean.TRUE.equals(command.enabled()) ? 1 : 0);
        }
        automationRuleMapper.updateById(rule);
        auditRule(ruleId, "UPDATE", operator, "Updated rule " + rule.getRuleName());
        return toRuleView(rule);
    }

    @Override
    @Transactional
    public void deleteAutomationRule(Long ruleId, String operator) {
        DispatchAutomationRuleEntity rule = requireRule(ruleId);
        rule.setDeleted(1);
        automationRuleMapper.updateById(rule);
        auditRule(ruleId, "DELETE", operator, "Deleted rule " + rule.getRuleName());
    }

    @Override
    @Transactional
    public RuleView toggleAutomationRule(Long ruleId, String operator) {
        DispatchAutomationRuleEntity rule = requireRule(ruleId);
        rule.setEnabled(rule.getEnabled() != null && rule.getEnabled() == 1 ? 0 : 1);
        automationRuleMapper.updateById(rule);
        auditRule(ruleId, "TOGGLE", operator, "Toggled rule " + rule.getRuleName() + " enabled=" + rule.getEnabled());
        return toRuleView(rule);
    }

    @Override
    public List<AuditView> listAutomationRuleAudit(Long ruleId) {
        requireRule(ruleId);
        return automationRuleAuditMapper.selectList(new LambdaQueryWrapper<DispatchAutomationRuleAuditEntity>()
                        .eq(DispatchAutomationRuleAuditEntity::getRuleId, ruleId)
                        .orderByDesc(DispatchAutomationRuleAuditEntity::getCreatedAt))
                .stream()
                .map(audit -> new AuditView(audit.getId(), audit.getRuleId(), audit.getAction(),
                        audit.getOperator(), audit.getDetail(), audit.getCreatedAt()))
                .toList();
    }

    private RuleView toRuleView(DispatchAutomationRuleEntity rule) {
        return new RuleView(rule.getId(), rule.getParkId(), rule.getRuleName(),
                rule.getConditionType(), rule.getConditionValue(), rule.getActionType(),
                rule.getActionParamsJson(), Integer.valueOf(1).equals(rule.getEnabled()), rule.getUpdatedAt());
    }

    private void applyRuleFields(DispatchAutomationRuleEntity rule, RuleCommand command) {
        rule.setParkId(command.parkId());
        rule.setRuleName(command.ruleName().trim());
        rule.setConditionType(command.conditionType());
        rule.setConditionValue(command.conditionValue());
        rule.setActionType(command.actionType());
        rule.setActionParamsJson(command.actionParamsJson());
    }

    private void auditRule(Long ruleId, String action, String operator, String detail) {
        DispatchAutomationRuleAuditEntity audit = new DispatchAutomationRuleAuditEntity();
        audit.setRuleId(ruleId);
        audit.setAction(action);
        audit.setOperator(operator);
        audit.setDetail(detail);
        audit.setCreatedAt(LocalDateTime.now());
        automationRuleAuditMapper.insert(audit);
    }

    private DispatchAutomationRuleEntity requireRule(Long ruleId) {
        DispatchAutomationRuleEntity rule = automationRuleMapper.selectOne(new LambdaQueryWrapper<DispatchAutomationRuleEntity>()
                .eq(DispatchAutomationRuleEntity::getId, ruleId)
                .eq(DispatchAutomationRuleEntity::getDeleted, 0));
        if (rule == null) {
            throw new BusinessException("RULE_NOT_FOUND", "规则不存在");
        }
        return rule;
    }
}
