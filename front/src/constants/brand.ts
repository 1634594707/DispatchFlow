/** DispatchFlow 视觉标识色板（与暗色指挥中心主题统一，青蓝色系） */
export const BRAND_COLORS = {
  primary: '#56B9C8',
  primaryDark: '#438F9B',
  primaryLight: '#7FDBE8',
  primaryDeep: '#326F78',
  onPrimary: '#04121A',
  textPrimary: '#EEF2F6',
  textSecondary: '#A3ADBA',
} as const

export const BRAND_AVATAR_GRADIENTS = {
  default: `linear-gradient(135deg, ${BRAND_COLORS.primaryLight} 0%, ${BRAND_COLORS.primaryDeep} 100%)`,
  admin: `linear-gradient(135deg, ${BRAND_COLORS.primaryLight} 0%, ${BRAND_COLORS.primaryDeep} 100%)`,
  operator: 'linear-gradient(135deg, #66BB6A 0%, #2E7D32 100%)',
  fieldOps: 'linear-gradient(135deg, #FFA726 0%, #EF6C00 100%)',
  viewer: 'linear-gradient(135deg, #90A4AE 0%, #546E7A 100%)',
} as const
