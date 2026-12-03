<template>
  <ChartCard v-bind="$attrs" :tabs="tabs" body-class="h-70 w-full" />
</template>
<script lang="ts" setup name="SiteAnalysis">
  import ChartCard from './ChartCard.vue';

  defineOptions({ inheritAttrs: false });

  // 卡片外壳同步渲染，页签内的图表按需下载，下载与绘制期间显示骨架屏
  const tabs = [
    {
      key: 'tab1',
      tab: '流量趋势',
      loader: () => import('./VisitAnalysis.vue'),
    },
    {
      key: 'tab2',
      tab: '访问量',
      loader: () => import('./VisitAnalysisBar.vue'),
    },
  ];
</script>
