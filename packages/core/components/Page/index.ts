export { default as PageFooter } from './src/PageFooter.vue';
export { default as PageWrapper } from './src/PageWrapper.vue';

export const PageWrapperFixedHeightKey = 'PageWrapperFixedHeight';

// CSS 全高开关（供页面内表格决定使用 CSS 还是 JS 高度计算）
export const PageWrapperCssFullHeightKey = 'PageWrapperCssFullHeight';

// 小窗口下抽屉是否已被外层 PageWrapper 占用（嵌套时只有最外层使用抽屉）
export const PageWrapperMobileDrawerKey = 'PageWrapperMobileDrawer';
