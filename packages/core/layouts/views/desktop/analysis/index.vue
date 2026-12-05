<template>
  <div class="jeesite-analysis m-0">
    <GrowCard class="enter-y" />
    <SiteAnalysis class="enter-y !my-1.5" />
    <div class="enter-y md:flex mb-1.5">
      <ChartCard title="转化率" :loader="loadVisitRadar" class="w-full md:w-1/3" />
      <ChartCard title="访问来源" :loader="loadVisitSource" class="w-full !my-1.5 md:w-1/3 !md:mx-1.5 !md:my-0" />
      <ChartCard title="成交占比" :loader="loadSalesProductPie" class="w-full md:w-1/3" />
    </div>
    <footer
      class="my-1.5 flex flex-wrap items-center justify-between gap-2 rounded border py-2 pl-4 pr-[50px] text-sm text-secondary"
    >
      <div>
        © {{ currentYear }} {{ title }} - Powered By
        <a class="hover:text-primary color-gray-500" href="https://jeesite.com" target="_blank">JeeSite</a>
      </div>
      <div>{{ t('当前版本') }}：{{ appVersion }}</div>
    </footer>
  </div>
</template>
<script lang="ts" setup name="Analysis">
  import GrowCard from './components/GrowCard.vue';
  import ChartCard from './components/ChartCard.vue';
  import SiteAnalysis from './components/SiteAnalysis.vue';
  import { useGlobSetting } from '@jeesite/core/hooks/setting';
  import { useI18n } from '@jeesite/core/hooks/web/useI18n';
  import { useUserStore } from '@jeesite/core/store/modules/user';

  // 卡片外壳同步渲染，先显示骨架屏；图表组件（含 echarts）在骨架屏出现后再下载，绘制完成后替换骨架屏
  const loadVisitRadar = () => import('./components/VisitRadar.vue');
  const loadVisitSource = () => import('./components/VisitSource.vue');
  const loadSalesProductPie = () => import('./components/SalesProductPie.vue');

  const { t } = useI18n();
  const globSetting = useGlobSetting();
  const userStore = useUserStore();
  const title = userStore.getPageCacheByKey('title', globSetting.title);
  const currentYear = new Date().getFullYear();
  const appVersion = userStore.getPageCacheByKey('version') || '';
</script>
<style class="less">
  .jeesite-analysis {
    .ant-card {
      border-radius: 10px !important;
    }
  }
</style>
