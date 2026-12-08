package com.fsd.admin.service.impl;

import com.fsd.admin.service.EffectivePolicyAdminService;
import com.fsd.admin.vo.AdminEffectivePolicyResponse;
import com.fsd.dispatch.fleet.policy.FleetEnergyThresholdResolver;
import com.fsd.dispatch.service.DispatchStrategyRuntimeService;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class EffectivePolicyAdminServiceImpl implements EffectivePolicyAdminService {

    private final DispatchStrategyRuntimeService strategyRuntimeService;
    private final FleetEnergyThresholdResolver thresholdResolver;

    public EffectivePolicyAdminServiceImpl(DispatchStrategyRuntimeService strategyRuntimeService,
                                           FleetEnergyThresholdResolver thresholdResolver) {
        this.strategyRuntimeService = strategyRuntimeService;
        this.thresholdResolver = thresholdResolver;
    }

    @Override
    public AdminEffectivePolicyResponse getEffectivePolicy(Long parkId) {
        DispatchStrategyRuntimeService.EffectiveEnergyPolicy energy =
                strategyRuntimeService.effectiveEnergyPolicy(parkId);
        List<FleetEnergyThresholdResolver.ThresholdSource> sources = thresholdResolver.describe();
        FleetEnergyThresholdResolver.ThresholdSource returnToCharge =
                findBySuffix(sources, "return-to-charge-threshold");
        FleetEnergyThresholdResolver.ThresholdSource critical = findBySuffix(sources, "critical-soc-threshold");
        FleetEnergyThresholdResolver.ThresholdSource low = findBySuffix(sources, "low-soc-threshold");
        FleetEnergyThresholdResolver.ThresholdSource chargeComplete =
                findBySuffix(sources, "charge-complete-soc");
        LocalDateTime resolvedAt = sources.stream()
                .map(FleetEnergyThresholdResolver.ThresholdSource::resolvedAt)
                .filter(java.util.Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(LocalDateTime.now());
        return AdminEffectivePolicyResponse.builder()
                .parkId(parkId)
                .minAssignableSoc(energy.minAssignableSoc())
                .minAssignableSource(energy.minAssignableSource())
                .profileId(energy.profileId())
                .profileName(energy.profileName())
                .returnToChargeSoc(thresholdResolver.getReturnToChargeThreshold())
                .returnToChargeSource(returnToCharge == null ? "YAML" : returnToCharge.source())
                .returnToChargeResolvedAt(returnToCharge == null ? null : returnToCharge.resolvedAt())
                .criticalSoc(critical == null ? null : critical.value())
                .lowSoc(low == null ? null : low.value())
                .chargeCompleteSoc(chargeComplete == null ? null : chargeComplete.value())
                .resolvedAt(resolvedAt)
                .build();
    }

    private FleetEnergyThresholdResolver.ThresholdSource findBySuffix(
            List<FleetEnergyThresholdResolver.ThresholdSource> sources, String suffix) {
        return sources.stream()
                .filter(source -> source.key() != null && source.key().endsWith(suffix))
                .findFirst()
                .orElse(null);
    }
}
