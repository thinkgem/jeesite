<!--
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 * @author Vben、ThinkGem
-->
<template>
  <div v-bind="$attrs" class="jeesite-form-group" :style="{ '--form-group-title-indent': `${titleIndent}px` }">
    <div :class="`title ${props.collapsed !== undefined ? 'cursor-pointer' : ''}`" @click="handleTitleClick">
      <slot></slot>
      <Icon
        v-if="props.collapsed !== undefined"
        class="pl-2"
        :icon="innerCollapsed ? 'i-ant-design:plus-circle-outlined' : 'i-ant-design:minus-circle-outlined'"
      />
    </div>
  </div>
</template>
<script lang="ts" setup name="JeeSiteFormGroup">
  import { PropType, computed, ref, watchEffect } from 'vue';
  import { Icon } from '@jeesite/core/components/Icon';
  import { screenEnum } from '@jeesite/core/enums/breakpointEnum';

  const props = defineProps({
    collapsed: {
      type: [Boolean, undefined] as PropType<boolean | undefined>,
      default: undefined,
    },
    // 表单容器宽度：由 BasicForm 自动布局时注入，按表单大小而非浏览器视口调整标题边距
    formWidth: {
      type: [Number, undefined] as PropType<number | undefined>,
      default: undefined,
    },
  });

  // 小于 xs 左边距为 0，否则 12px
  const titleIndent = computed(() => (props.formWidth != null && props.formWidth < screenEnum.XS ? 0 : 12));

  const emit = defineEmits(['collapsed']);

  const innerCollapsed = ref<boolean>(false);

  watchEffect(() => {
    innerCollapsed.value = !!props.collapsed;
  });

  function handleTitleClick() {
    innerCollapsed.value = !innerCollapsed.value;
    emit('collapsed', innerCollapsed.value);
  }
</script>
<style lang="less">
  @prefix-cls: ~'jeesite-form-group';

  .@{prefix-cls} {
    position: relative;

    .title {
      //width: 100%;
      font-size: 15px;
      //font-style: oblique;
      padding: 0 0 3px 8px;
      // 随表单容器宽度调整：小于 sm 为 0，否则 12px
      margin: 0 0 20px var(--form-group-title-indent, 12px);
      border-bottom: 1px solid @header-light-bottom-border-color;
      color: fade(@primary-color, 90%);
    }

    &::before {
      content: '';
      position: absolute;
      top: 4px;
      left: var(--form-group-title-indent, 12px);
      width: 3px;
      height: 17px;
      background-color: fade(@primary-color, 80%);
      border-radius: 4px;
    }
  }
</style>
