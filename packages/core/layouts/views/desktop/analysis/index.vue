<template>
  <div class="jeesite-analysis m-0">
    <GrowCard class="enter-y" />
    <SiteAnalysis class="enter-y !my-1.5" />
    <div class="enter-y md:flex mb-1.5">
      <ChartCard title="转化率" :loader="loadVisitRadar" class="w-full md:w-1/3" />
      <ChartCard title="访问来源" :loader="loadVisitSource" class="w-full !my-1.5 md:w-1/3 !md:mx-1.5 !md:my-0" />
      <ChartCard title="成交占比" :loader="loadSalesProductPie" class="w-full md:w-1/3" />
    </div>
  </div>
</template>
<script lang="ts" setup name="Analysis">
  import GrowCard from './components/GrowCard.vue';
  import ChartCard from './components/ChartCard.vue';
  import SiteAnalysis from './components/SiteAnalysis.vue';

  // 卡片外壳同步渲染，先显示骨架屏；图表组件（含 echarts）在骨架屏出现后再下载，绘制完成后替换骨架屏
  const loadVisitRadar = () => import('./components/VisitRadar.vue');
  const loadVisitSource = () => import('./components/VisitSource.vue');
  const loadSalesProductPie = () => import('./components/SalesProductPie.vue');
</script>
<style class="less">
  .jeesite-analysis {
    .ant-card {
      border-radius: 10px !important;
    }
  }
</style>
