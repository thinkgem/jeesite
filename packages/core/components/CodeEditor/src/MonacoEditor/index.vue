<template>
  <div
    ref="editContainer"
    class="jeesite-code-editor relative"
    :class="{ bordered: props.bordered }"
    :style="getContainerStyle"
  >
    <div
      v-if="props.allowFullscreen || props.showFindButton || $slots.rightTools"
      class="absolute right-5 z-10 pt-[4px]"
    >
      <slot name="rightTools"></slot>
      <span v-if="props.showFindButton" class="mr-3 cursor-pointer" @click="openFind">
        <Icon icon="i-ant-design:search-outlined" :title="t('搜索')" />
      </span>
      <span v-if="props.allowFullscreen" @click="isFullScreen = !isFullScreen" class="cursor-pointer">
        <Icon
          :icon="isFullScreen ? `i-material-symbols:close-fullscreen` : `i-material-symbols:open-in-full`"
          :title="t('缩放')"
        />
      </span>
    </div>
  </div>
</template>
<script lang="ts" setup name="MonacoEditor">
  import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
  import 'monaco-editor/esm/nls.messages.zh-cn.js';
  import type { editor } from 'monaco-editor';
  import * as monaco from 'monaco-editor';
  import { Icon } from '@jeesite/core/components/Icon';
  import { useAppStore } from '@jeesite/core/store/modules/app';
  import { useI18n } from '@jeesite/core/hooks/web/useI18n';

  interface MonacoEditorProps {
    config?: editor.IStandaloneEditorConstructionOptions;
    language?: string;
    lineNumbers?: 'off' | 'on';
    theme?: 'vs-light' | 'vs-dark';
    value?: string;
    readonly?: boolean;
    showFindButton?: boolean;
    allowFullscreen?: boolean;
    bordered?: boolean;
    height?: number;
  }

  const props = withDefaults(defineProps<MonacoEditorProps>(), {
    config: () => ({
      minimap: { enabled: false },
      padding: { top: 5, bottom: 5 },
      selectOnLineNumbers: true,
    }),
    language: 'json',
    lineNumbers: 'on',
    value: '',
    readonly: false,
    showFindButton: true,
    theme: 'vs-light',
    allowFullscreen: true,
    bordered: true,
  });

  const emit = defineEmits(['update:value', 'change']);

  const { t } = useI18n();
  const appStore = useAppStore();
  const isFullScreen = ref(false);

  const editContainer = ref<HTMLElement | null>(null);
  let monacoEditor: monaco.editor.IStandaloneCodeEditor | null = null;

  onMounted(() => {
    monacoEditor = monaco.editor.create(editContainer.value as HTMLElement, {
      ...props.config,
      automaticLayout: true,
      fontSize: 14,
      language: props.language,
      lineNumbers: props.lineNumbers,
      lineNumbersMinChars: 4,
      readOnly: props.readonly,
      scrollBeyondLastLine: false,
      theme: appStore.getDarkMode === 'dark' ? 'vs-dark' : props.theme,
    });

    monacoEditor.onDidChangeModelContent(() => {
      const currenValue = monacoEditor?.getValue();
      emit('update:value', currenValue);
      emit('change', currenValue);
    });

    watch(
      () => props.value,
      async (value) => {
        await nextTick();
        const oldValue = monacoEditor?.getValue();
        if (value !== oldValue) {
          setValue(value ? value : '');
        }
      },
      { immediate: true },
    );

    watch(
      () => props.language,
      async (value) => {
        setLanguage(value);
      },
      { immediate: true },
    );

    // 创建时已按当前主题初始化，仅主题实际变化时切换，避免挂载时重复 setTheme 引发闪动
    watch(
      () => appStore.getDarkMode,
      (value) => {
        monaco.editor.setTheme(value === 'dark' ? 'vs-dark' : props.theme);
      },
    );

    // 高度变化时再同步行号与折叠，避免在 computed 中调用 updateOptions 触发重绘
    watch(
      () => props.height,
      async () => {
        await nextTick();
        showHideLineNumber();
      },
    );

    showHideLineNumber();
    // redoEditorHeight();
    // 查找框按钮的 hover 提示在部分容器内会反复进出闪动，拦截 mouseover 不触发 Monaco hover 服务
    editContainer.value?.addEventListener('mouseover', handleFindMouseOver, true);
  });

  onBeforeUnmount(() => {
    editContainer.value?.removeEventListener('mouseover', handleFindMouseOver, true);
  });

  function handleFindMouseOver(e: MouseEvent) {
    const target = e.target as HTMLElement | null;
    if (target?.closest('.find-widget')) {
      e.stopPropagation();
    }
  }

  /** 打开编辑器内置查找框（只读模式同样可用，替换功能由 Monaco 自动隐藏） */
  function openFind() {
    monacoEditor?.trigger('', 'actions.find', null);
  }

  function setValue(text: string) {
    monacoEditor?.setValue(text || '');
  }

  function setLanguage(language: string) {
    const model = monacoEditor?.getModel();
    if (model) {
      if (language == 'groovy') {
        language = 'java';
      } else if (language == 'beetl') {
        language = 'html';
      }
      monaco.editor.setModelLanguage(model, language);
    }
  }

  function insertText(text: string) {
    // 获取光标位置
    const position = monacoEditor?.getPosition();
    if (!position) {
      return;
    }
    // 在光标位置插入值
    monacoEditor?.executeEdits('', [
      {
        range: new monaco.Range(position.lineNumber, position.column, position.lineNumber, position.column),
        text,
      },
    ]);
    // 更新光标位置
    monacoEditor?.setPosition({
      ...position,
      column: position.column + text.length,
    });
    monacoEditor?.focus();
  }

  const getContainerStyle = computed(() => {
    const style: any = {};
    if (props.height) {
      style.height = `${props.height}px`;
    }
    if (isFullScreen.value) {
      Object.assign(style, {
        position: 'fixed',
        top: '0',
        left: '0',
        right: '0',
        bottom: '0',
        zIndex: '2999',
        height: '100%',
      });
    }
    return style;
  });

  function showHideLineNumber() {
    if (!props.height) return;
    const multiLine = props.height > 50;
    monacoEditor?.updateOptions({
      folding: multiLine,
      lineNumbers: multiLine ? 'on' : 'off',
    });
  }

  defineExpose({
    setLanguage,
    insertText,
    setValue,
  });
</script>
<style lang="less">
  .jeesite-code-editor {
    width: 100%;

    &.bordered {
      border: 1px solid @border-color-light;
    }

    &.bordered,
    .monaco-editor,
    .overflow-guard {
      border-radius: 6px;
    }

    .monaco-editor {
      .view-overlays {
        .current-line-exact {
          border: 0;
        }
      }
    }

    // 匹配计数仅作展示，不响应悬浮，避免触发原生 title 与悬浮提示反复闪动
    .find-widget .matchesCount {
      pointer-events: none;
    }
  }

  [data-theme='dark'] {
    .jeesite-code-editor {
      &.bordered {
        border-color: #444;
      }
    }
  }
</style>
