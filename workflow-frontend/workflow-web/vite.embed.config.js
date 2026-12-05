import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { workflowBoundaryPlugin } from '../scripts/workflow-boundary.mjs'
import { flowExtensionsPlugin } from './build/extensions/vite-plugin.mjs'
import { resolve } from 'path'

/**
 * Embed Runtime 独立构建。
 *
 * 动态 Entry HTML 由后端按 Launch 的父 Origin 输出精确 CSP，因此这里必须提供
 * 不带 hash 的稳定同源资源名。FORM 运行时直接打包 Flow 的完整 renderer、字段与
 * 扩展 registry；禁止再用 alias/stub 裁剪，否则未来新增组件会再次发生 Embed 漂移。
 */
export default defineConfig({
  plugins: [flowExtensionsPlugin(), vue(), workflowBoundaryPlugin('pc')],
  // Library mode 不会像普通 Vite 应用一样替换 Vue bundler 的 Node 环境探测；
  // 若保留裸 process.env，独立 iframe 会在浏览器启动阶段直接失败。
  define: {
    'process.env.NODE_ENV': JSON.stringify('production'),
    'process.env': JSON.stringify({})
  },
  resolve: {
    dedupe: ['vue', 'pinia', 'vue-router'],
    alias: {
      '@': resolve(__dirname, 'src')
    }
  },
  build: {
    outDir: 'dist/embed-assets',
    emptyOutDir: false,
    // 后端只链接入口样式；library mode 不会为动态加载的原生表单补载 CSS。
    cssCodeSplit: false,
    lib: {
      entry: resolve(__dirname, 'src/embed/embed-main.js'),
      formats: ['es'],
      fileName: () => 'embed-main.js',
      cssFileName: 'embed-main'
    }
  }
})
