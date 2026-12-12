import type { RuleObject } from 'antdv-next/dist/form/types';
import type { ComponentType } from './types/index';
import type { FormProps } from './types/form';
import { useI18n } from '@jeesite/core/hooks/web/useI18n';
import { screenEnum } from '@jeesite/core/enums/breakpointEnum';
import { dateUtil } from '@jeesite/core/utils/dateUtil';
import { isNumber } from '@jeesite/core/utils/is';

/**
 * 解析表单实际布局：auto 时按表单容器宽度切换到垂直布局
 */
export function resolveFormLayout(layout: FormProps['layout'], formWidth: number | null | undefined) {
  if (layout !== 'auto') {
    return layout ?? 'horizontal';
  }
  return formWidth != null && formWidth < screenEnum.XS ? 'vertical' : 'horizontal';
}

/**
 * @description: 生成placeholder
 */
export function createPlaceholderMessage(component: ComponentType) {
  const { t } = useI18n();
  if (component.includes('Input') || component.includes('Complete')) {
    return t('common.inputText');
  }
  if (component.includes('Picker')) {
    return t('common.chooseText');
  }
  if (
    component.includes('Select') ||
    component.includes('Cascader') ||
    component.includes('Checkbox') ||
    component.includes('Radio') ||
    component.includes('Switch')
  ) {
    // return `请选择${label}`;
    return t('common.chooseText');
  }
  return '';
}

const DATE_TYPE = ['DatePicker', 'MonthPicker', 'WeekPicker', 'TimePicker'];

function genType() {
  return [...DATE_TYPE, 'RangePicker'];
}

export const dateItemType = genType();

export function setComponentRuleType(rule: RuleObject, component: ComponentType, valueFormat: string) {
  if (['DatePicker', 'MonthPicker', 'WeekPicker', 'TimePicker'].includes(component)) {
    rule.type = valueFormat ? 'string' : 'object';
  } else if (['RangePicker', 'Upload', 'CheckboxGroup', 'TimePicker'].includes(component)) {
    rule.type = 'array';
  } else if (['InputNumber'].includes(component)) {
    rule.type = 'number';
  }
}

export function processDateValue(value: Recordable | any, component: ComponentType, componentProps: any) {
  if (!value || !component) return value;
  const { valueFormat } = componentProps;
  if (dateItemType.includes(component)) {
    if (Array.isArray(value)) {
      const arr: any[] = [];
      for (const val of value) {
        if (valueFormat) {
          arr.push(val ? dateUtil(val).format(valueFormat) : null);
        } else {
          arr.push(val ? dateUtil(val) : null);
        }
      }
      return arr;
    } else if (valueFormat) {
      return dateUtil(value).format(valueFormat);
    } else {
      return dateUtil(value);
    }
  }
  return value;
}

export function processNumberValue(value: Recordable, component: ComponentType) {
  if (!value || !component) return value;
  if (['Input', 'InputPassword', 'InputSearch', 'InputTextArea'].includes(component)) {
    return isNumber(value) ? `${value}` : value;
  }
  return value;
}
