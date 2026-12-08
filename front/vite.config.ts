import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import { resolve } from 'path'
import { existsSync, readFileSync } from 'fs'
import { visualizer } from 'rollup-plugin-visualizer'
import { VitePWA } from 'vite-plugin-pwa'
import Components from 'unplugin-vue-components/vite'
import { AntDesignVueResolver } from 'unplugin-vue-components/resolvers'
import { dispatchMockPlugin } from './mock/mockPlugin'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')

  return {
  plugins: [
    vue(),
    // 本地无后端时的 mock（仅 serve 生效）：vite --mode mock 或 VITE_USE_MOCK=true 时启用，默认不加载
    ...(mode === 'mock' || env.VITE_USE_MOCK === 'true' ? [dispatchMockPlugin()] : []),
    // antd 按需引入：模板中的 <a-*> 组件自动解析，替代 main.ts 的整包 app.use(Antd)
    // antd 4 为 CSS-in-JS，无需 importStyle；图标仍显式 import，不走自动解析
    Components({
      resolvers: [AntDesignVueResolver({ importStyle: false, resolveIcons: false })],
      dts: 'src/components.d.ts',
    }),
    VitePWA({
      strategies: 'injectManifest',
      srcDir: 'src',
      filename: 'sw.ts',
      registerType: 'autoUpdate',
      // 不再用 includeAssets：injectManifest.globPatterns 已覆盖根目录与 icons/ 下的图标，
      // 且 includeAssets 条目在 manifestTransforms 之后追加，会导致预缓存重复
      manifest: {
        id: '/?source=pwa',
        name: 'DispatchFlow 无人车调度平台',
        short_name: 'DispatchFlow',
        description: '无人车调度管理平台 — 调度工作台、车辆监控、运营分析',
        theme_color: '#0D1117',
        background_color: '#0D1117',
        display: 'standalone',
        orientation: 'any',
        start_url: '/workbench',
        scope: '/',
        categories: ['business', 'productivity', 'utilities'],
        lang: 'zh-CN',
        icons: [
          {
            src: '/icons/icon-192x192.svg',
            sizes: '192x192',
            type: 'image/svg+xml',
            purpose: 'any maskable',
          },
          {
            src: '/icons/icon-512x512.svg',
            sizes: '512x512',
            type: 'image/svg+xml',
            purpose: 'any maskable',
          },
        ],
        shortcuts: [
          {
            name: '调度工作台',
            short_name: '工作台',
            url: '/workbench',
          },
          {
            name: '车辆监控',
            short_name: '车辆',
            url: '/vehicles',
          },
          {
            name: '运营分析',
            short_name: '分析',
            url: '/analytics',
          },
        ],
      },
      // injectManifest 模式下 workbox 字段无效，预缓存只看这里。
      // 只预缓存应用外壳（入口 html/js/css、vue 运行时、图标）；
      // 各路由块与字体由 sw.ts 的 static-assets 规则在运行时缓存。
      // 部署期配置不能进预缓存：否则改了 Key 但旧 Service Worker 仍返回旧文件。
      injectManifest: {
        globPatterns: ['index.html', '*.{svg,png,ico}', 'icons/*.svg', 'assets/*.{js,css}'],
        globIgnores: ['**/runtime-config.js', '**/runtime-config.example.js'],
        // 路由块与入口块同名 index-*，无法按文件名区分；
        // 这里只保留 index.html 实际引用的 assets（入口 js/css、vue-vendor、amap、fonts.css）
        manifestTransforms: [
          async (entries) => {
            const htmlPath = resolve(__dirname, 'dist/index.html')
            if (!existsSync(htmlPath)) return { manifest: entries, warnings: ['index.html not found, precache unfiltered'] }
            const html = readFileSync(htmlPath, 'utf8')
            const referenced = new Set(html.match(/assets\/[^"'\s>]+/g) ?? [])
            // includeAssets 与 globPatterns 会重复产出图标条目，按 url 去重
            const seen = new Set<string>()
            // manifest.icons 中的图标由插件在 manifestTransforms 之后追加，这里先排除以免重复
            const manifestIcons = new Set(['icons/icon-192x192.svg', 'icons/icon-512x512.svg'])
            const manifest = entries.filter((e) => {
              if (manifestIcons.has(e.url)) return false
              if (e.url.startsWith('assets/') && !referenced.has(e.url)) return false
              if (seen.has(e.url)) return false
              seen.add(e.url)
              return true
            })
            return { manifest, warnings: [] }
          },
        ],
      },
      devOptions: {
        // 开发环境禁用 SW 注册，避免 sw.ts 在 dev 下被作为模块加载导致的 MIME 类型错误；
        // 生产环境仍通过构建产物正常注册。
        enabled: false,
        type: 'module',
        navigateFallback: 'index.html',
      },
    }),
    mode === 'analyze'
      ? visualizer({
          filename: 'dist/bundle-stats.html',
          gzipSize: true,
          open: false,
        })
      : undefined,
  ].filter(Boolean),
  resolve: {
    alias: {
      '@': resolve(__dirname, 'src'),
    },
  },
  css: {
    preprocessorOptions: {
      less: {
        modifyVars: {
          'font-family': "'Plus Jakarta Sans', -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif",
        },
        javascriptEnabled: true,
      },
    },
  },
  server: {
    port: 3000,
    proxy: {
      '/api': {
        target: env.VITE_API_PROXY || 'http://localhost:8080',
        changeOrigin: true,
      },
    },
  },
  build: {
    // P2-3: 构建目标与 sourcemap 配置
    target: 'es2020',
    sourcemap: mode === 'analyze',
    // antd 改为按路由拆分后单块应明显变小，阈值收回到 600kB 以捕获回归
    chunkSizeWarningLimit: 600,
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (!id.includes('node_modules')) {
            return
          }
          // antd 与图标不再强制合块：已按需引入，交给 Rollup 按路由自然拆分，
          // 首屏只加载实际用到的组件
          if (id.includes('leaflet')) {
            return 'leaflet'
          }
          if (id.includes('@amap/amap-jsapi-loader') || id.includes('amap-jsapi')) {
            return 'amap'
          }
          if (id.includes('@fontsource')) {
            return 'fonts'
          }
          // 仅匹配精确包路径，避免把 vue-types / @vueuse 等第三方包误并入 vue-vendor
          if (/[\\/]node_modules[\\/](vue|@vue[\\/][^\\/]+|vue-router|pinia)[\\/]/.test(id)) {
            return 'vue-vendor'
          }
          // axios 与 antd 无交叉依赖，单独拆块可让入口块回到 600kB 以下且不引入循环
          if (/[\\/]node_modules[\\/]axios[\\/]/.test(id)) {
            return 'vendor-axios'
          }
          // 其余依赖不设兜底块，避免把 antd 内部依赖强塞进共享块形成循环
        },
      },
    },
  },
  }
})
