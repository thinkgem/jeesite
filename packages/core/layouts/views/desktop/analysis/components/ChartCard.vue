<!--
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 * @author ThinkGem
-->
<!-- 图表卡片：卡片外壳同步渲染并先显示骨架屏，图表组件按需下载、绘制完成后撤掉骨架屏 -->
<template>
  <Card v-bind="$attrs" :title="title" :tab-list="tabList" :active-tab-key="activeKey" @tab-change="handleTabChange">
    <ChartSkeleton :loading="!chartReady" :class="bodyClass">
      <component :is="chartComponent" @ready="handleChartReady" />
    </ChartSkeleton>
  </Card>
</template>
<script lang="ts" setup name="ChartCard">
  import { computed, ref, watch } from 'vue';
  import { Card } from 'antdv-next';
  import { ChartSkeleton } from '@jeesite/core/components/Chart';
  import { createAsyncComponent } from '@jeesite/core/utils/factory/createAsyncComponent';

  defineOptions({ inheritAttrs: false });

  interface ChartTab {
    key: string;
    tab: string;
    loader: () => Promise<any>;
  }

  const props = defineProps({
    // 卡片标题
    title: {
      type: String,
      default: undefined,
    },
    // 图表组件懒加载入口（单图表）
    loader: {
      type: Function as PropType<() => Promise<any>>,
      default: undefined,
    },
    // 多页签图表：切换页签时加载对应图表，未加载或未绘制完成前显示骨架屏
    tabs: {
      type: Array as PropType<ChartTab[]>,
      default: () => [],
    },
    // 图表区域高度，需与图表组件内部高度一致，骨架屏按同一高度占位
    bodyClass: {
      type: String,
      default: 'h-75 w-full',
    },
  });

  const activeKey = ref(props.tabs.length > 0 ? props.tabs[0].key : '');
  const chartReady = ref(false);

  const tabList = computed(() =>
    props.tabs.length > 0 ? props.tabs.map(({ key, tab }) => ({ key, tab })) : undefined,
  );

  const currentLoader = computed<Fn | undefined>(() => {
    if (props.tabs.length === 0) return props.loader;
    return props.tabs.find((item) => item.key === activeKey.value)?.loader;
  });

  // 每个图表单独懒加载，下载期间由骨架屏占位
  const chartComponent = computed(() => (currentLoader.value ? createAsyncComponent(currentLoader.value) : undefined));

  function handleTabChange(key: string) {
    activeKey.value = key;
  }

  function handleChartReady() {
    chartReady.value = true;
  }

  // 切换页签后重新加载图表，先回到骨架屏状态
  watch(activeKey, () => {
    chartReady.value = false;
  });
</script>
