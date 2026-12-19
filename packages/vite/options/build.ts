/**
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 * @author ThinkGem
 */
import type { BuildOptions } from 'vite';

// 现代浏览器支持列表 https://cn.vitejs.dev/config/build-options.html#build-target
export const viteTarget = ['chrome111', 'edge111', 'firefox114', 'safari16.4'];
// 低版本浏览器支持列表，VITE_LEGACY 参数开启时有效 https://www.npmjs.com/package/@vitejs/plugin-legacy
export const legacyTargets = ['chrome>=87', 'edge>=88', 'firefox>=78', 'safari>=14'];

// 创建 Vite 构建配置选项
export function createBuildOptions(viteEnv: ViteEnv): BuildOptions {
  const timestamp = new Date().getTime();
  return {
    target: viteTarget,
    cssTarget: viteTarget,
    outDir: viteEnv.VITE_OUTPUT_DIR ?? 'dist',
    reportCompressedSize: false,
    chunkSizeWarningLimit: 5000,
    cssCodeSplit: true,
    rolldownOptions: {
      output: {
        // strictExecutionOrder: true,
        entryFileNames: `assets/[name]-[hash]-${timestamp}.js`,
        chunkFileNames: `assets/[name]-[hash]-${timestamp}.js`,
        assetFileNames: `assets/[name]-[hash]-${timestamp}.[ext]`,
        comments: false,
        codeSplitting: {
          minSize: 50_000,
          groups: [
            {
              name: 'vue',
              test: /node_modules[\\/](vue|vue-router|@vue|vue-demi|pinia|lodash-es|dayjs|axios|qs|path-to-regexp)[\\/]/,
              priority: 800,
            },
            {
              name: 'ant',
              test: /node_modules[\\/](antdv-next|@antdv-next|@ant-design)[\\/]/,
              priority: 700,
            },
            {
              name: 'login',
              test: /layouts[\\/]views[\\/]login[\\/](Login|useLogin)|components[\\/]ValidCode[\\/]/,
              priority: 600,
            },
            {
              name: 'initial',
              tags: ['$initial'],
              priority: 100,
              includeDependenciesRecursively: false,
            },
          ],
        },
        minify: {
          compress: { dropConsole: viteEnv.VITE_DROP_CONSOLE, dropDebugger: true },
        },
      },
    },
  };
}
