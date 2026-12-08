const MOBILE_CLIENT_ID_KEY = 'fsd_mobile_client_id'
const CLIENT_ID_PATTERN = /^[A-Za-z0-9._:-]{8,64}$/

function randomClientId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return 'mob-' + Date.now() + '-' + Math.random().toString(36).slice(2, 10)
}

/**
 * P2-01：匿名移动端没有账号体系，用浏览器持久 UUID 作为「我的订单」的下单归属。
 * 换设备或清 localStorage 后历史不跟随 —— 这是当前产品口径下唯一稳定的匿名标识。
 */
export function resolveMobileClientId(): string {
  try {
    const stored = localStorage.getItem(MOBILE_CLIENT_ID_KEY)?.trim()
    if (stored && CLIENT_ID_PATTERN.test(stored)) return stored
    const created = randomClientId()
    localStorage.setItem(MOBILE_CLIENT_ID_KEY, created)
    return created
  } catch {
    return randomClientId()
  }
}
