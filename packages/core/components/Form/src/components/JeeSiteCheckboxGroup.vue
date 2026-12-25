<!--
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 * @description 支持字典类型、支持 API 接口
 * @author ThinkGem
-->
<template>
  <CheckboxGroup v-bind="getAttrs" v-model:value="state" @click="handleFetch">
    <template v-for="item in getOptions" :key="`${item.value}`">
      <Checkbox :value="item.value" :disabled="item.disabled">
        {{ item.label }}
      </Checkbox>
    </template>
    <LoadingOutlined v-if="loading" spin />
  </CheckboxGroup>
</template>
<script lang="ts" setup name="JeeSiteCheckboxGroup">
  import { PropType, computed, onMounted, ref, unref, watch } from 'vue';
  import { Checkbox, CheckboxGroup } from 'antdv-next';
  import { LoadingOutlined } from '@antdv-next/icons';
  import { get, omit } from 'lodash-es';
  import { isEmpty, isFunction, isString } from '@jeesite/core/utils/is';
  import { propTypes } from '@jeesite/core/utils/propTypes';
  import { useRuleFormItem } from '@jeesite/core/hooks/component/useFormItem';
  import { useAttrs } from '@jeesite/core/hooks/core/useAttrs';
  import { useDict } from '@jeesite/core/components/Dict';

  type OptionsItem = { label: string; value: string | number | boolean; disabled?: boolean };
  type CheckboxItem = string | OptionsItem;

  const props = defineProps({
    value: {
      type: [Array, Object, String, Number] as PropType<Array<any> | object | string | number>,
    },
    options: {
      type: Array as PropType<CheckboxItem[]>,
      default: () => [],
    },
    api: {
      type: Function as PropType<(arg?: Recordable) => Promise<any>>,
      default: null,
    },
    params: {
      type: Object as PropType<Recordable>,
      default: () => ({}),
    },
    resultField: propTypes.string.def(''),
    immediate: propTypes.bool.def(false),
    dictType: propTypes.string,
    dictFilter: {
      type: Function as PropType<Fn>,
    },
  });

  const emit = defineEmits(['change', 'update:value', 'options-change', 'click']);

  const attrs = useAttrs();
  const { state } = useRuleFormItem(props);
  const optionsRef = ref<CheckboxItem[]>(props.options);
  const isFirstLoad = ref<boolean>(false);
  const loading = ref<boolean>(false);

  const getAttrs = computed(() => {
    return omit(
      { ...unref(attrs), ...(props as Recordable) },
      'options',
      'params',
      'api',
      'resultField',
      'immediate',
      'dictFilter',
    );
  });

  watch(
    () => props.dictType,
    () => {
      if (!isEmpty(props.dictType)) {
        const { initSelectOptions } = useDict();
        initSelectOptions(optionsRef, props.dictType, props.dictFilter);
      }
    },
    { immediate: true },
  );

  watch(
    () => props.options,
    () => {
      optionsRef.value = props.options;
      emit('options-change', unref(optionsRef));
    },
  );

  watch(
    () => props.params,
    () => {
      isFirstLoad.value && fetch();
    },
    { deep: true },
  );

  watch(
    () => props.immediate,
    (v) => {
      v && !isFirstLoad.value && fetch();
    },
  );

  onMounted(async () => {
    if (props.options && props.options.length > 0) {
      optionsRef.value = props.options;
    }
    if (props.immediate) {
      await fetch();
      isFirstLoad.value = true;
    }
  });

  async function fetch() {
    const { api } = props;
    if (!api || !isFunction(api)) return;
    optionsRef.value = [];
    try {
      loading.value = true;
      let res = await api(props.params);
      if (props.resultField) {
        res = get(res, props.resultField) || [];
      }
      if (Array.isArray(res)) {
        optionsRef.value = res;
      }
      emit('options-change', unref(optionsRef));
    } catch (error) {
      console.warn(error);
    } finally {
      loading.value = false;
    }
  }

  async function handleFetch() {
    if (!props.immediate && !unref(isFirstLoad)) {
      await fetch();
      isFirstLoad.value = true;
    }
    emit('click');
  }

  const getOptions = computed((): OptionsItem[] => {
    const options = unref(optionsRef);
    if (!options || options?.length === 0) return [];
    const isStringArr = options.some((item) => isString(item));
    if (!isStringArr) return options as OptionsItem[];
    return options.map((item) => ({ label: item, value: item })) as OptionsItem[];
  });
</script>
<style lang="less">
  .ant-checkbox-wrapper {
    margin-right: 0;
    margin-left: 4px;
  }

  .ant-checkbox-checked {
    .ant-checkbox-inner {
      opacity: 0.9;
    }
  }
</style>
