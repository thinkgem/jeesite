import type { Ref } from 'vue';
import type { FormProps, FormSchema } from '../types/form';

import { computed, unref } from 'vue';
import { isNumber } from '@jeesite/core/utils/is';
import { resolveFormLayout } from '../helper';

export function useItemLabelWidth(schemaItemRef: Ref<FormSchema>, propsRef: Ref<FormProps>) {
  return computed(() => {
    const schemaItem = unref(schemaItemRef);
    const { labelCol = {}, wrapperCol = {} } = schemaItem.itemProps || {};
    const { labelWidth, disabledLabelWidth } = schemaItem;

    const {
      labelWidth: globalLabelWidth,
      labelCol: globalLabelCol,
      wrapperCol: globWrapperCol,
      layout,
      formWidth,
    } = unref(propsRef);
    // 垂直布局标签在上方，控件宽度不应再扣除标签宽度
    const isVertical = resolveFormLayout(layout, formWidth) === 'vertical';

    // If labelWidth is set globally, all items setting
    if ((!globalLabelWidth && !labelWidth && !globalLabelCol) || disabledLabelWidth) {
      return {
        labelCol: { ...labelCol, style: { textAlign: 'left' } },
        wrapperCol,
      };
    }
    let width = labelWidth || globalLabelWidth;
    const col = { ...globalLabelCol, ...labelCol };
    const wrapCol = { ...globWrapperCol, ...wrapperCol };

    if (width) {
      width = isNumber(width) ? `${width}px` : width;
    }

    return {
      labelCol: { style: isVertical ? undefined : { width }, ...col },
      wrapperCol: { style: isVertical ? undefined : { width: `calc(100% - ${width})` }, ...wrapCol },
    };
  });
}
