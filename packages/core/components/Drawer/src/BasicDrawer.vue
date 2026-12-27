<template>
  <Drawer v-bind="getBindValues" :closable="false" @close="onClose">
    <template #title v-if="!$slots.title">
      <DrawerHeader :title="getMergeProps.title" :isDetail="isDetail" :showDetailBack="showDetailBack" @close="onClose">
        <template #titleToolbar>
          <slot name="titleToolbar"></slot>
        </template>
      </DrawerHeader>
    </template>
    <template v-else #title>
      <slot name="title"></slot>
    </template>
    <template #extra>
      <Tooltip :title="t('component.drawer.cancelText')" placement="bottom">
        <Icon icon="i-ant-design:close-outlined" class="anticon-close cursor-pointer" @click="onClose" />
      </Tooltip>
    </template>
    <div v-if="widthResize" class="ew-resize" @mousedown="onMousedown"></div>
    <ScrollContainer
      ref="scrollContainerRef"
      :style="getScrollContentStyle"
      v-loading="getLoading"
      :loading-tip="loadingText || t('common.loadingText')"
    >
      <slot></slot>
    </ScrollContainer>
    <DrawerFooter v-bind="getProps" @close="onClose" @ok="handleOk" :height="getFooterHeight">
      <template #[item]="data" v-for="item in Object.keys($slots)">
        <slot :name="item" v-bind="data || {}"></slot>
      </template>
    </DrawerFooter>
  </Drawer>
</template>
<script lang="ts" setup name="BasicDrawer">
  import type { DrawerInstance, DrawerProps } from './typing';
  import {
    ref,
    shallowRef,
    computed,
    watch,
    unref,
    toRaw,
    getCurrentInstance,
    CSSProperties,
    watchEffect,
    nextTick,
  } from 'vue';
  import { Drawer } from 'antdv-next';
  import { useI18n } from '@jeesite/core/hooks/web/useI18n';
  import { isFunction, isNumber } from '@jeesite/core/utils/is';
  import { deepMerge } from '@jeesite/core/utils';
  import { Tooltip } from 'antdv-next';
  import { Icon } from '@jeesite/core/components/Icon';
  import DrawerFooter from './components/DrawerFooter.vue';
  import DrawerHeader from './components/DrawerHeader.vue';
  import { ScrollContainer } from '@jeesite/core/components/Container';
  import { basicProps } from './props';
  import { useAttrs } from '@jeesite/core/hooks/core/useAttrs';
  import { useBreakpoint } from '@jeesite/core/hooks/event/useBreakpoint';

  defineOptions({
    inheritAttrs: false,
  });

  const props = defineProps(basicProps);
  const emit = defineEmits(['open-change', 'ok', 'close', 'register', 'update:open']);
  const attrs = useAttrs();
  const openRef = ref(false);
  const propsRef = ref<Partial<Nullable<DrawerProps>>>(null);
  const scrollContainerRef = shallowRef<InstanceType<typeof ScrollContainer>>();

  const { t } = useI18n();
  const { realWidthRef, screenEnum } = useBreakpoint();

  const drawerInstance: DrawerInstance = {
    getDrawerProps,
    setDrawerProps,
    emitOpen: undefined,
  };

  const instance = getCurrentInstance();
  if (instance) {
    emit('register', drawerInstance, instance.uid);
  }

  const getMergeProps = computed((): DrawerProps => {
    return deepMerge(toRaw(props), unref(propsRef));
  });

  const getWrapClassName = computed(() => {
    return `jeesite-basic-drawer ${props.wrapClassName || ''}`;
  });

  const getProps = computed((): DrawerProps => {
    const opt = {
      placement: 'right',
      ...unref(attrs),
      ...deepMerge(toRaw(props), unref(propsRef)),
      open: unref(openRef),
    };
    opt.title = undefined;
    const { isDetail, width, class: wrapClassName, getContainer } = opt;
    if (isDetail) {
      if (!width) {
        opt.width = '100%';
      }
      const detailCls = 'jeesite-basic-drawer__detail';
      opt.class = wrapClassName ? `${wrapClassName} ${detailCls}` : detailCls;

      if (!getContainer) {
        opt.getContainer = `.jeesite-layout-content` as any;
      }
    } else {
      opt.class = unref(getWrapClassName);
    }
    // 小屏幕直接全屏抽屉
    if (unref(realWidthRef) < screenEnum.SM) {
      opt.width = '100%';
    }
    return opt as DrawerProps;
  });

  const getBindValues = computed((): DrawerProps => {
    const values = {
      ...attrs,
      ...unref(getProps),
      open: unref(openRef),
    } as any;
    if (typeof values?.width === 'string') {
      let width = Number(values.width);
      if (!isNaN(width)) values.width = width;
    }
    // 将 width 属性转换为 size 属性以避免警告
    if (values.width !== undefined) {
      values.size = values.width;
      delete values.width;
    }
    // 将 maskStyle 属性转换为 styles.mask 以避免警告
    if (values.maskStyle !== undefined) {
      values.styles = values.styles || {};
      values.styles.mask = values.maskStyle;
      delete values.maskStyle;
    }
    delete values['loading'];
    delete values['wrapClassName'];
    return values;
  });

  // Custom implementation of the bottom button,
  const getFooterHeight = computed(() => {
    const { footerHeight, showFooter } = unref(getProps);
    if (showFooter && footerHeight) {
      return isNumber(footerHeight) ? `${footerHeight}px` : `${footerHeight.replace('px', '')}px`;
    }
    return `0px`;
  });

  const getScrollContentStyle = computed((): CSSProperties => {
    const footerHeight = unref(getFooterHeight);
    return {
      position: 'relative',
      height: `calc(100% - ${footerHeight})`,
    };
  });

  const getLoading = computed(() => {
    return !!unref(getProps)?.loading;
  });

  watchEffect(() => {
    openRef.value = !!props.open;
  });

  watch(
    () => unref(openRef),
    (v) => {
      emit('open-change', v);
      emit('update:open', v);
      instance && drawerInstance.emitOpen?.(v, instance.uid);
      nextTick(() => {
        if (props.scrollTop && v && unref(scrollContainerRef)) {
          unref(scrollContainerRef)?.scrollTo?.(0, 0);
        }
      });
    },
    {
      immediate: false,
    },
  );

  // Cancel event
  async function onClose(e: Recordable) {
    const { closeFunc } = unref(getProps);
    if (closeFunc && isFunction(closeFunc)) {
      const res = await closeFunc();
      openRef.value = !res;
      return;
    }
    openRef.value = false;
    emit('close', e);
  }

  function handleOk(e: Event) {
    emit('ok', e);
  }

  const onMousedown = function (e) {
    const wrapper = e.target.closest('.ant-drawer-content-wrapper') as HTMLElement;
    if (!wrapper) return;
    wrapper.style.transition = 'none';
    const w = wrapper.clientWidth;
    const x = e.clientX;
    const l = e.target.offsetLeft;
    let isDown = true;
    window.onmousemove = (e) => {
      if (!isDown) {
        return;
      }
      const nl = e.clientX - (x - l);
      wrapper.style.width = w - nl + 'px';
    };
    window.onmouseup = () => {
      window.onmousemove = null;
    };
  };

  function getDrawerProps(): Partial<DrawerProps> {
    return getProps.value;
  }

  function setDrawerProps(props: Partial<DrawerProps>): void {
    if (typeof props.loading != 'undefined') {
      props.confirmLoading = props.loading;
    }
    // Keep the last setDrawerProps
    // propsRef.value = deepMerge(unref(propsRef) || ({} as any), props);
    propsRef.value = { ...(unref(propsRef) as Recordable), ...props } as Recordable;
    if (Reflect.has(props, 'open')) {
      openRef.value = !!props.open;
    }
  }

  defineExpose({
    open: (loading = false) => {
      setDrawerProps({ open: true, loading });
    },
    close: () => {
      setDrawerProps({ open: false });
    },
    loading: () => {
      setDrawerProps({ loading: true });
    },
    closeLoading: () => {
      setDrawerProps({ loading: false });
    },
    confirmLoading: () => {
      setDrawerProps({ confirmLoading: true });
    },
    closeConfirmLoading: () => {
      setDrawerProps({ confirmLoading: false });
    },
    getProps: getDrawerProps,
    setProps: setDrawerProps,
  });
</script>
<style lang="less">
  // 标题栏高度：与对话框（BasicModal）保持统一
  @header-height: 52px;
  @detail-header-height: 40px;
  @prefix-cls-detail: ~'jeesite-basic-drawer__detail';

  .jeesite.ant-drawer .jeesite-basic-drawer {
    overflow: hidden;

    .ew-resize {
      position: absolute;
      top: 0;
      left: -1px;
      height: 100%;
      width: 2px;
      z-index: 1000;
      cursor: ew-resize;
      user-select: none;
      // background: @border-color-light;

      // 扩大命中区域，视觉上仍保持细线
      &::before {
        content: '';
        position: absolute;
        top: 0;
        left: -2px;
        width: 6px;
        height: 100%;
      }

      &:hover {
        background: @border-color-light;
      }
    }

    .ant-drawer {
      &-header {
        // 与对话框统一：标题栏高度 52px
        // 注意：antd 默认 flex: 0（flex-basis: 0），而内容是纵向 flex 布局，主轴尺寸优先取 flex-basis，
        // 只写 height 会被忽略（去掉上下 padding 后高度直接变 0），必须把 basis 改回 auto
        flex: 0 0 auto;
        height: @header-height;
        padding: 0 24px;
        box-sizing: border-box;
      }

      &-body {
        height: calc(100% - @header-height);
        padding: 0;
        background-color: @component-background;

        > .scrollbar {
          > .scrollbar__wrap {
            display: flex;
            flex-direction: column;

            > .scrollbar__view {
              display: flex;
              flex-direction: column;
              flex: 1 1 0;
              min-height: 0;
              margin: 16px 16px 5px;

              > .ant-form,
              > .ant-tabs {
                margin-right: 5px;

                &:first-child {
                  margin-top: 20px;
                }
              }
            }
          }

          > .is-horizontal {
            display: none;
          }
        }
      }

      &-title {
        font-weight: normal;

        .anticon {
          color: @primary-color;
        }
      }

      &-extra {
        .anticon-close {
          opacity: 0.6;
          color: @text-color-base;

          &:hover {
            color: @error-color;
            opacity: 1;
          }
        }
      }
    }
  }

  .@{prefix-cls-detail} {
    position: absolute;
    overflow: hidden;

    .ant-drawer {
      &-body {
        height: calc(100% - @detail-header-height);
        padding: 0 !important;

        > .scrollbar {
          > .scrollbar__wrap {
            > .scrollbar__view {
              margin: 10px;
            }
          }

          .is-horizontal {
            display: none;
          }
        }
      }

      &-header {
        // 同上：纵向 flex 下需把 flex-basis 改为 auto，height 才生效
        flex: 0 0 auto;
        width: 100%;
        height: @detail-header-height;
        padding: 0;
        border-top: 1px solid @border-color-base;
        box-sizing: border-box;
      }

      &-title {
        height: 100%;
      }

      &-close {
        height: @detail-header-height;
        line-height: @detail-header-height;
      }
    }
  }
</style>
