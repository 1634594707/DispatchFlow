export interface DispatchStrategyProfile {
  id: number
  profileName: string
  profileType: 'PRODUCTION' | 'EXPERIMENT'
  active: boolean
  grayPercent?: number
  parkId?: number | null
  weightDistance: number
  weightSocMargin: number
  weightPluggedStandbyBonus: number
  minAssignableSoc: number
  fullSoc: number
  energyRecoveryMode?: string
  remark?: string
  updatedAt?: string
}

export interface DispatchStrategyUpsertPayload {
  profileName: string
  profileType: string
  grayPercent?: number
  parkId?: number | null
  weightDistance: number
  weightSocMargin: number
  weightPluggedStandbyBonus: number
  minAssignableSoc: number
  fullSoc: number
  energyRecoveryMode?: string
  remark?: string
}

/** 工作台展示的当前生效阈值（P1-05）。 */
export interface EffectivePolicy {
  parkId?: number | null
  minAssignableSoc: number
  /** PROFILE = 策略档案覆盖；YAML = 未命中档案。 */
  minAssignableSource: string
  profileId?: number | null
  profileName?: string | null
  returnToChargeSoc: number
  /** REDIS = 热更新值；YAML = 回退配置值。 */
  returnToChargeSource: string
  returnToChargeResolvedAt?: string | null
  criticalSoc?: number | null
  lowSoc?: number | null
  chargeCompleteSoc?: number | null
  resolvedAt?: string | null
}

export interface StrategyChangeLog {
  id: number
  profileId: number
  profileName: string
  changeType: string
  operatorName?: string
  changeSummary?: string
  createdAt: string
}
