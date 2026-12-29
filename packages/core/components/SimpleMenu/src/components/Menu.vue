<template>
  <ul ref="menuRef" :class="getClass">
    <li class="jeesite-menu-slider-indicator" :style="indicatorStyle" aria-hidden="true"></li>
    <slot></slot>
  </ul>
</template>

<script lang="ts" setup name="Menu">
  import type { PropType, CSSProperties } from 'vue';
  import type { SubMenuProvider } from './types';
  import {
    ref,
    computed,
    onMounted,
    onBeforeUnmount,
    watchEffect,
    watch,
    nextTick,
    getCurrentInstance,
    provide,
  } from 'vue';

  import { propTypes } from '@jeesite/core/utils/propTypes';
  import { createSimpleRootMenuContext } from './useSimpleMenuContext';
  import { mitt } from '@jeesite/core/utils/mitt';

  const props = defineProps({
    theme: propTypes.oneOf(['light', 'dark']).def('light'),
    activeName: propTypes.oneOfType([propTypes.string, propTypes.number]),
    openNames: {
      type: Array as PropType<string[]>,
      default: () => [],
    },
    accordion: propTypes.bool.def(true),
    width: propTypes.string.def('100%'),
    collapsedWidth: propTypes.string.def('48px'),
    indentSize: propTypes.number.def(16),
    collapse: propTypes.bool.def(true),
    activeSubMenuNames: {
      type: Array as PropType<(string | number)[]>,
      default: () => [],
    },
  });

  const emit = defineEmits(['select', 'open-change']);

  const rootMenuEmitter = mitt<any>();
  const instance = getCurrentInstance();

  const currentActiveName = ref<string | number>('');
  const openedNames = ref<(string | number)[]>([]);

  const isRemoveAllPopup = ref(false);

  createSimpleRootMenuContext({
    rootMenuEmitter: rootMenuEmitter,
    activeName: currentActiveName,
  });

  const getClass = computed(() => {
    const { theme } = props;
    return [
      'jeesite-menu',
      `jeesite-menu-${theme}`,
      'jeesite-menu-vertical',
      'jeesite-menu-slider-enabled',
      {
        ['jeesite-menu-collapse']: props.collapse,
      },
    ];
  });

  const menuRef = ref<HTMLUListElement | null>(null);
  const indicatorStyle = ref<CSSProperties>({ opacity: 0, transform: 'translate3d(0, 0, 0)' });
  let indicatorReady = false;
  let rafId = 0;
  let trackingUntil = 0;
  let resizeObserver: ResizeObserver | null = null;

  // 滑动指示器跟随当前选中的叶子菜单项，折叠态回退到可见的激活父级菜单
  function updateIndicator() {
    const menu = menuRef.value;
    if (!menu) return;
    const target = findIndicatorTarget(menu);
    if (!target) {
      indicatorStyle.value = { ...indicatorStyle.value, opacity: 0 };
      return;
    }
    const menuRect = menu.getBoundingClientRect();
    const targetRect = target.getBoundingClientRect();
    const style: CSSProperties = {
      opacity: 1,
      width: `${targetRect.width - 4}px`,
      height: `${targetRect.height}px`,
      transform: `translate3d(${targetRect.left - menuRect.left}px, ${targetRect.top - menuRect.top}px, 0)`,
    };
    // 首次定位直接落位，避免从左上角滑入
    if (!indicatorReady) {
      indicatorReady = true;
      indicatorStyle.value = { ...style, transition: 'none' };
      requestAnimationFrame(() => {
        indicatorStyle.value = style;
      });
    } else {
      indicatorStyle.value = style;
    }
  }

  function findIndicatorTarget(menu: HTMLUListElement): HTMLElement | null {
    const leaf = menu.querySelector<HTMLElement>('li.jeesite-menu-item-active:not(.jeesite-menu-submenu)');
    if (leaf && isVisible(leaf, menu)) return leaf;
    // 侧边栏折叠后，叶子项随子菜单隐藏，指示回退到当前激活的一级父级菜单
    if (!menu.classList.contains('jeesite-menu-collapse')) return null;
    const parent =
      menu.querySelector<HTMLElement>(':scope > li.jeesite-menu-item-active.jeesite-menu-submenu') ||
      menu.querySelector<HTMLElement>(
        ':scope > li.jeesite-menu-submenu > .jeesite-menu-submenu-title.jeesite-menu-submenu-active',
      )?.parentElement;
    return parent && isVisible(parent, menu) ? parent : null;
  }

  function isVisible(el: HTMLElement, menu: HTMLUListElement): boolean {
    let parent: HTMLElement | null = el;
    while (parent && parent !== menu) {
      if (getComputedStyle(parent).display === 'none' || parent.style.height === '0px') return false;
      parent = parent.parentElement;
    }
    return true;
  }

  function scheduleUpdate() {
    cancelAnimationFrame(rafId);
    updateIndicator();
    // 子菜单展开/收起动画期间短暂跟随，动画结束后立即停止
    trackingUntil = performance.now() + 180;
    const tick = () => {
      updateIndicator();
      if (performance.now() < trackingUntil) {
        rafId = requestAnimationFrame(tick);
      }
    };
    rafId = requestAnimationFrame(tick);
  }

  watch(
    () => [props.activeName, props.openNames, props.activeSubMenuNames, props.collapse, props.theme],
    () => nextTick(scheduleUpdate),
    { deep: true, flush: 'post' },
  );

  watchEffect(() => {
    openedNames.value = props.openNames;
  });

  watchEffect(() => {
    if (props.activeName) {
      currentActiveName.value = props.activeName;
    }
  });

  watch(
    () => props.openNames,
    () => {
      nextTick(() => {
        updateOpened();
      });
    },
  );

  function updateOpened() {
    rootMenuEmitter.emit('on-update-opened', openedNames.value);
  }

  function addSubMenu(name: string | number) {
    if (openedNames.value.includes(name)) return;
    openedNames.value.push(name);
    updateOpened();
  }

  function removeSubMenu(name: string | number) {
    openedNames.value = openedNames.value.filter((item) => item !== name);
    updateOpened();
  }

  function removeAll() {
    openedNames.value = [];
    updateOpened();
  }

  function sliceIndex(index: number) {
    if (index === -1) return;
    openedNames.value = openedNames.value.slice(0, index + 1);
    updateOpened();
  }

  provide<SubMenuProvider>(`subMenu:${instance?.uid}`, {
    addSubMenu,
    removeSubMenu,
    getOpenNames: () => openedNames.value,
    removeAll,
    isRemoveAllPopup,
    sliceIndex,
    level: 0,
    props: props as any,
  });

  onBeforeUnmount(() => {
    cancelAnimationFrame(rafId);
    resizeObserver?.disconnect();
    rootMenuEmitter.clear();
  });

  onMounted(() => {
    scheduleUpdate();
    if (menuRef.value && typeof ResizeObserver !== 'undefined') {
      resizeObserver = new ResizeObserver(() => scheduleUpdate());
      resizeObserver.observe(menuRef.value);
    }
    rootMenuEmitter.on('on-update-opened', () => nextTick(scheduleUpdate));
    rootMenuEmitter.on('on-update-active-name:submenu', () => nextTick(scheduleUpdate));
    rootMenuEmitter.on('open-name-change', () => nextTick(scheduleUpdate));
    openedNames.value = !props.collapse ? [...props.openNames] : [];
    updateOpened();
    rootMenuEmitter.on('on-menu-item-select', ({ name, item }) => {
      currentActiveName.value = name;

      nextTick(() => {
        props.collapse && removeAll();
      });
      emit('select', name, item);
    });

    rootMenuEmitter.on('open-name-change', ({ name, opened }) => {
      if (opened && !openedNames.value.includes(name)) {
        openedNames.value.push(name);
      } else if (!opened) {
        const index = openedNames.value.findIndex((item) => item === name);
        index !== -1 && openedNames.value.splice(index, 1);
      }
    });
  });
</script>
<style lang="less">
  @import './menu.less';
</style>
