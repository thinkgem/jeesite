<template>
  <div class="jeesite-resizer" :style="getWrapStyleRef" @mousedown="onMouseDown">
    <div class="resiezer-toggler" :title="`${t('common.hideText')}/${t('common.showText')}`" @click="toggle">
      <span class="resizer-content">
        <slot v-if="$slots.default"></slot>
        <span v-else>
          <Icon :icon="getCaretIcon" />
        </span>
      </span>
    </div>
  </div>
</template>
<script lang="ts" setup name="JeeSiteResizer">
  import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue';
  import { useI18n } from '@jeesite/core/hooks/web/useI18n';
  import { Icon } from '@jeesite/core/components/Icon';
  import { useEventListener } from '@jeesite/core/hooks/event/useEventListener';

  const props = defineProps({
    position: {
      type: String as PropType<'left' | 'right' | 'top' | 'bottom'>,
      default: 'left',
    },
    collapsed: {
      type: Boolean,
      default: false,
    },
  });

  const emit = defineEmits(['move', 'update:collapsed']);

  const { t } = useI18n();
  const isCollapsed = ref<boolean>(false);
  const drift = reactive({
    lastX: 0,
    lastY: 0,
  });
  let dragging = false;
  let previousUserSelect = '';

  watch(
    () => props.collapsed,
    () => {
      isCollapsed.value = props.collapsed;
    },
    { immediate: true },
  );

  const getWrapStyleRef = computed(() => {
    if (props.position === 'top' || props.position === 'bottom') {
      return { width: '100%', cursor: isCollapsed.value ? 'default' : 'row-resize' };
    } else {
      return { cursor: isCollapsed.value ? 'default' : 'col-resize' };
    }
  });

  const getCaretIcon = computed(() => {
    if (!isCollapsed.value && props.position == 'top') {
      return 'i-ant-design:caret-up-outlined';
    }
    if (!isCollapsed.value && props.position == 'bottom') {
      return 'i-ant-design:caret-down-outlined';
    }
    if (!isCollapsed.value && props.position == 'left') {
      return 'i-ant-design:caret-left-outlined';
    }
    if (!isCollapsed.value && props.position == 'right') {
      return 'i-ant-design:caret-right-outlined';
    }
    if (isCollapsed.value && props.position == 'top') {
      return 'i-ant-design:caret-down-outlined';
    }
    if (isCollapsed.value && props.position == 'bottom') {
      return 'i-ant-design:caret-up-outlined';
    }
    if (isCollapsed.value && props.position == 'left') {
      return 'i-ant-design:caret-right-outlined';
    }
    if (isCollapsed.value && props.position == 'right') {
      return 'i-ant-design:caret-left-outlined';
    }
    return 'i-ant-design:holder-outlined';
  });

  useEventListener({
    el: document,
    name: 'mouseup',
    listener: onMouseUp,
    wait: 0,
  });

  function onMouseDown(event) {
    if (isCollapsed.value) {
      return;
    }
    // 拖拽时禁用文本选择，避免经过页面文字时将其选中
    event.preventDefault();
    dragging = true;
    previousUserSelect = document.body.style.userSelect;
    document.body.style.userSelect = 'none';
    drift.lastX = event.screenX;
    drift.lastY = event.screenY;
    document.addEventListener('mousemove', onMouseMove);
  }

  function onMouseMove(event) {
    emit('move', event, drift.lastX - event.screenX, drift.lastY - event.screenY);
    drift.lastX = event.screenX;
    drift.lastY = event.screenY;
  }

  function onMouseUp() {
    if (!dragging) {
      return;
    }
    dragging = false;
    document.body.style.userSelect = previousUserSelect;
    document.removeEventListener('mousemove', onMouseMove);
    drift.lastX = 0;
    drift.lastY = 0;
  }

  onBeforeUnmount(onMouseUp);

  function toggle() {
    isCollapsed.value = !isCollapsed.value;
    emit('update:collapsed', isCollapsed.value);
  }
</script>
<style lang="less">
  .jeesite-resizer {
    z-index: 100;
    display: flex;
    justify-content: center;
    align-items: center;
    width: 6px;
    overflow: hidden;
    user-select: none;

    .resiezer-toggler {
      cursor: pointer;
      width: 6px;
      position: relative;

      .resizer-content {
        padding: 15px 0;
        margin-top: -10px;
        font-size: 9px;
        color: @text-color-secondary;
        user-select: none;
        position: absolute;
        left: -1.5px;
      }

      :hover {
        background-color: @border-color-base;
        //border-radius: @border-radius-base;
        border-radius: 45%;
      }

      .anticon span:hover {
        background-color: @text-color-base;
      }
    }
  }
</style>
