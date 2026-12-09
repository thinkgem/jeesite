<!--
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 * @author ThinkGem
-->
<template>
  <div class="jeesite-lines-input w-full">
    <SpaceCompact v-for="(item, index) in items" :key="item.key" block class="mb-2">
      <Input
        v-model:value="item.value"
        :maxlength="maxlength"
        :placeholder="placeholder"
        :disabled="disabled"
        class="flex-1 min-w-0"
        @change="sync"
      />
      <Button :title="upText || t('上移')" :disabled="disabled" @click="handleMoveUp(index)">
        <template #icon>
          <Icon icon="i-ant-design:up-circle-outlined" class="jeesite-lines-input__icon" />
        </template>
      </Button>
      <Button :title="addText || t('新增')" :disabled="disabled || items.length >= max" @click="handleInsert(index)">
        <template #icon>
          <Icon icon="i-ant-design:plus-circle-outlined" class="jeesite-lines-input__icon" />
        </template>
      </Button>
      <Button :title="removeText || t('删除')" :disabled="disabled" @click="handleRemove(index)">
        <template #icon>
          <Icon icon="i-ant-design:minus-circle-outlined" class="jeesite-lines-input__icon" />
        </template>
      </Button>
    </SpaceCompact>
  </div>
</template>
<script lang="ts" setup name="JeeSiteLinesInput">
  import { computed, ref, watch } from 'vue';
  import { Button, Input, SpaceCompact } from 'antdv-next';
  import { Icon } from '@jeesite/core/components/Icon';
  import { useI18n } from '@jeesite/core/hooks/web/useI18n';
  import { linesInputProps } from './props';

  type LineItem = { key: number; value: string };

  const props = defineProps(linesInputProps);

  const emit = defineEmits(['update:value']);

  const { t } = useI18n();

  // 分隔符，未设置时按英文逗号处理
  const separator = computed(() => props.separator || ',');

  // 拆分：按分隔符拆分，去掉每行首尾空白与空行
  function toItems(value?: string): LineItem[] {
    const sep = separator.value;
    const list = (value || '')
      .split(sep === '\n' ? /[\r\n]+/ : sep)
      .map((item) => item.trim())
      .filter(Boolean);
    // 底部不提供添加按钮，至少要保留 min 行（默认 1 行）供输入
    while (list.length < Math.max(props.min, 1)) {
      list.push('');
    }
    return list.map((item) => ({ key: nextKey(), value: item }));
  }

  // 合并：每行一项，使用分隔符拼接
  function toValue(list: LineItem[]): string {
    return list
      .map((item) => (item.value || '').trim())
      .filter(Boolean)
      .join(separator.value);
  }

  let keySeed = 0;
  function nextKey() {
    keySeed += 1;
    return keySeed;
  }

  const items = ref<LineItem[]>(toItems(props.value));

  function sync() {
    emit('update:value', toValue(items.value));
  }

  // 任意一行内容变化（含清空）都同步回绑定值
  watch(items, sync, { deep: true });

  watch(
    () => [props.value, props.separator],
    () => {
      // 值未变化时不重建列表，避免输入过程中光标跳动
      if ((props.value || '') !== toValue(items.value)) {
        items.value = toItems(props.value);
      }
    },
  );

  // 上移一行
  function handleMoveUp(index: number) {
    if (index <= 0 || props.disabled) {
      return;
    }
    const list = items.value;
    [list[index - 1], list[index]] = [list[index], list[index - 1]];
    sync();
  }

  // 在当前行下面插入一行
  function handleInsert(index: number) {
    if (props.disabled || items.value.length >= props.max) {
      return;
    }
    items.value.splice(index + 1, 0, { key: nextKey(), value: '' });
  }

  // 删除当前行；已到最少行数时只清空最后一个输入框的内容，不减少输入框
  function handleRemove(index: number) {
    if (props.disabled) {
      return;
    }
    if (items.value.length <= props.min) {
      items.value[items.value.length - 1].value = '';
      sync();
      return;
    }
    items.value.splice(index, 1);
    // 全部删完后保留一行空白，避免没有输入框可用
    if (items.value.length <= 0) {
      items.value.push({ key: nextKey(), value: '' });
    }
    sync();
  }

  defineExpose({
    getValue: () => toValue(items.value),
  });
</script>
<style lang="less">
  .jeesite-lines-input {
    button:not(:disabled) .jeesite-lines-input__icon {
      color: var(--ant-color-text-secondary);
    }
  }
</style>
