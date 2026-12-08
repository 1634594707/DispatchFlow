import type { CapacitorConfig } from '@capacitor/cli';

// 远程 URL 模式：APK 内 WebView 直接加载手机端服务。
// 部署时用 CAPACITOR_SERVER_URL 覆盖，默认值只是占位域名。
const serverUrl = process.env.CAPACITOR_SERVER_URL || 'https://app.dispatchflow.example.com';

const config: CapacitorConfig = {
  appId: 'online.aplicity.dispatchflow',
  appName: 'DispatchFlow',
  webDir: 'dist',
  // 前端代码更新无需重新打包 APK，路由守卫自动跳转到 /mobile/order
  server: {
    url: serverUrl,
    cleartext: true,
  },
  android: {
    allowMixedContent: true,
    captureInput: true,
    webContentsDebuggingEnabled: false,
  },
};

export default config;
