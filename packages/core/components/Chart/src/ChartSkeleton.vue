<!--
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 * @author ThinkGem
-->
<!-- 图表骨架加载屏：加载中在图表位置铺满骨架条，高度由父级 class/style 决定（如 h-70、h-75） -->
<template>
  <div class="jeesite-chart-skeleton">
    <div :class="['jeesite-chart-skeleton__content', { 'is-loading': loading }]">
      <slot></slot>
    </div>
    <div v-if="loading" class="jeesite-chart-skeleton__mask">
      <span v-for="row in SKELETON_ROWS" :key="row" class="jeesite-chart-skeleton__bar"></span>
    </div>
  </div>
</template>
<script lang="ts" setup name="ChartSkeleton">
  // 骨架条数量：按弹性高度均分，铺满整个图表区域
  const SKELETON_ROWS = 10;

  defineProps({
    // 加载中显示骨架屏
    loading: {
      type: Boolean,
      default: false,
    },
  });
</script>
<style lang="less">
  .jeesite-chart-skeleton {
    position: relative;
    width: 100%;

    &__content {
      height: 100%;

      // 骨架屏期间隐藏图表本体，但保留尺寸，保证 echarts 初始化时能取到宽高
      &.is-loading {
        visibility: hidden;
      }
    }

    // 骨架层覆盖在图表位置上，不参与布局，避免撑高卡片
    &__mask {
      position: absolute;
      inset: 0;
      z-index: 2;
      display: flex;
      flex-direction: column;
      gap: 12px;
      padding: 2px 0;
      overflow: hidden;
    }

    // 骨架条按剩余高度均分，保证任意高度下都能铺满
    &__bar {
      flex: 1 1 0;
      width: 100%;
      min-height: 0;
      border-radius: 4px;
      background-color: rgba(0, 0, 0, 0.06);
      background-image: linear-gradient(
        90deg,
        rgba(255, 255, 255, 0) 25%,
        rgba(255, 255, 255, 0.6) 37%,
        rgba(255, 255, 255, 0) 63%
      );
      background-size: 400% 100%;
      animation: jeesite-chart-skeleton-shimmer 1.4s ease infinite;

      // 最后两行收短，收尾更像内容文字
      &:nth-last-child(2) {
        width: 80%;
      }

      &:last-child {
        width: 60%;
      }
    }
  }

  html[data-theme='dark'] .jeesite-chart-skeleton__bar {
    background-color: rgba(255, 255, 255, 0.08);
    background-image: linear-gradient(
      90deg,
      rgba(255, 255, 255, 0) 25%,
      rgba(255, 255, 255, 0.09) 37%,
      rgba(255, 255, 255, 0) 63%
    );
  }

  @keyframes jeesite-chart-skeleton-shimmer {
    0% {
      background-position: 100% 50%;
    }

    100% {
      background-position: 0 50%;
    }
  }
</style>
