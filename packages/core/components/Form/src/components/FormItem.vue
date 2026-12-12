<!--
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 * @author Vben、ThinkGem
-->
<script lang="tsx">
  import type { PropType, Ref } from 'vue';
  import type { FormActionType, FormProps } from '../types/form';
  import type { FormSchema } from '../types/form';
  import type { Rule, RuleObject } from 'antdv-next/dist/form/types';
  import type { TableActionType } from '@jeesite/core/components/Table';
  import type { FormField, FormRecordable } from '@jeesite/types/record';
  import { defineComponent, computed, unref, toRefs } from 'vue';
  import { FormItem, Col, SpaceCompact, SpaceAddon } from 'antdv-next';
  import { componentMap } from '../componentMap';
  import { BasicHelp } from '@jeesite/core/components/Basic';
  import { screenEnum } from '@jeesite/core/enums/breakpointEnum';
  import { isBoolean, isFunction, isNull, isEmpty, isString } from '@jeesite/core/utils/is';
  import { getSlot } from '@jeesite/core/utils/helper/tsxHelper';
  import { createPlaceholderMessage, setComponentRuleType } from '../helper';
  import { cloneDeep } from 'lodash-es';
  import { useItemLabelWidth } from '../hooks/useLabelWidth';
  import { useI18n } from '@jeesite/core/hooks/web/useI18n';

  export default defineComponent({
    name: 'JeeSiteFormItem',
    inheritAttrs: false,
    props: {
      schema: {
        type: Object as PropType<FormSchema<FormRecordable>>,
        default: () => ({}),
      },
      formProps: {
        type: Object as PropType<FormProps<FormRecordable>>,
        default: () => ({}),
      },
      formModel: {
        type: Object as PropType<FormRecordable>,
        default: () => ({}),
      },
      setFormModel: {
        type: Function as PropType<(key: FormField, value: any) => void>,
        default: null,
      },
      defaultValues: {
        type: Object as PropType<Recordable>,
        default: () => ({}),
      },
      formActionType: {
        type: Object as PropType<Partial<FormActionType>>,
      },
      tableAction: {
        type: Object as PropType<Partial<TableActionType>>,
      },
      colLayout: {
        type: Boolean,
        default: true,
      },
    },
    setup(props, { slots }) {
      const { t } = useI18n();

      const { schema, formProps } = toRefs(props) as {
        schema: Ref<FormSchema>;
        formProps: Ref<FormProps>;
      };

      const itemLabelWidthProp = useItemLabelWidth(schema, formProps);

      const getValues = computed(() => {
        const { defaultValues, formModel, schema } = props;
        const { mergeDynamicData } = props.formProps;
        return {
          field: schema.field,
          model: formModel,
          values: {
            ...mergeDynamicData,
            ...defaultValues,
            ...formModel,
          } as Recordable,
          schema: schema,
        };
      });

      const getComponentsProps = computed(() => {
        const { schema, formModel, formActionType, tableAction } = props;
        let { componentProps = {} } = schema;
        if (isFunction(componentProps)) {
          componentProps = componentProps({ schema, formModel, tableAction, formActionType }) ?? {};
        }
        if (schema.component === 'ListSelect') {
          componentProps['formSchema'] = schema;
          componentProps['formActionType'] = formActionType;
        } else if (schema.component === 'InputPassword' && !componentProps['autocomplete']) {
          componentProps['autocomplete'] = 'false';
        } else if (schema.component === 'Divider') {
          componentProps = Object.assign({ type: 'horizontal' }, componentProps, {
            orientation: 'left',
            plain: true,
          });
        }
        return componentProps as Recordable;
      });

      const getDisable = computed(() => {
        const { disabled: globDisabled } = props.formProps;
        const { dynamicDisabled } = props.schema;
        const { disabled: itemDisabled = false } = unref(getComponentsProps);
        let disabled = !!globDisabled || itemDisabled;
        if (isBoolean(dynamicDisabled)) {
          disabled = dynamicDisabled;
        }
        if (isFunction(dynamicDisabled)) {
          disabled = dynamicDisabled(unref(getValues));
        }
        return disabled;
      });

      const getShow = computed((): { isShow: boolean; isIfShow: boolean } => {
        const { show, ifShow } = props.schema;
        const { showAdvancedButton } = props.formProps;
        const itemIsAdvanced = showAdvancedButton
          ? isBoolean(props.schema.isAdvanced)
            ? props.schema.isAdvanced
            : true
          : true;

        let isShow = true;
        let isIfShow = true;

        if (isBoolean(show)) {
          isShow = show;
        }
        if (isBoolean(ifShow)) {
          isIfShow = ifShow;
        }
        if (isFunction(show)) {
          isShow = show(unref(getValues));
        }
        if (isFunction(ifShow)) {
          isIfShow = ifShow(unref(getValues));
        }
        isShow = isShow && itemIsAdvanced;
        return { isShow, isIfShow };
      });

      const getRules = computed((): Rule[] => {
        const { rules: defRules = [], component, rulesMessageJoinLabel, label, dynamicRules, required } = props.schema;
        // console.log('getRules', props.schema.field);

        if (isFunction(dynamicRules)) {
          return dynamicRules(unref(getValues)) as Rule[];
        }

        let rules: Rule[] = cloneDeep(defRules) as Rule[];
        const { rulesMessageJoinLabel: globalRulesMessageJoinLabel } = props.formProps;

        const joinLabel = Reflect.has(props.schema, 'rulesMessageJoinLabel')
          ? rulesMessageJoinLabel
          : globalRulesMessageJoinLabel;
        const defaultMsg = createPlaceholderMessage(component) + `${joinLabel ? label : ''}`;

        function validator(rule: any, value: any) {
          const msg = rule.message || defaultMsg;
          if (value === undefined || isNull(value)) {
            // 空值
            return Promise.reject(msg);
          } else if (Array.isArray(value) && value.length === 0) {
            // 数组类型
            return Promise.reject(msg);
          } else if (typeof value === 'string' && value.trim() === '') {
            // 空字符串
            return Promise.reject(msg);
          } else if (
            typeof value === 'object' &&
            Reflect.has(value, 'checked') &&
            Reflect.has(value, 'halfChecked') &&
            Array.isArray(value.checked) &&
            Array.isArray(value.halfChecked) &&
            value.checked.length === 0 &&
            value.halfChecked.length === 0
          ) {
            // 非关联选择的tree组件
            return Promise.reject(msg);
          }
          return Promise.resolve();
        }

        const getRequired = isFunction(required) ? required(unref(getValues)) : required;

        if ((!rules || rules.length === 0) && getRequired) {
          rules = [{ required: getRequired, validator }];
        }

        const requiredRuleIndex: number = rules.findIndex((rule) => {
          // 确保 rule 是 RuleObject 类型而不是 RuleRender 函数
          if (typeof rule === 'function') return false;
          return Reflect.has(rule, 'required') && !Reflect.has(rule, 'validator');
        });

        if (requiredRuleIndex !== -1) {
          const rule = rules[requiredRuleIndex] as RuleObject;
          const { isShow } = unref(getShow);
          if (!isShow) {
            rule.required = false;
          }
          // rules: [{ required: true }] 时的验证应与直接写 required: true 的验证相同
          if (rule.required && !rule.validator) {
            rule.validator = validator;
          }
          if (component) {
            if (!Reflect.has(rule, 'type')) {
              rule.type = component === 'InputNumber' ? 'number' : 'string';
            }

            rule.message = rule.message || defaultMsg;

            if (component.includes('Input') || component.includes('Textarea')) {
              rule.whitespace = true;
            }
            const valueFormat = unref(getComponentsProps)?.valueFormat;
            setComponentRuleType(rule, component, valueFormat);
          }
        }

        // Maximum input length rule check
        const characterInx = rules.findIndex((val) => {
          // 确保 val 是 RuleObject 类型而不是 RuleRender 函数
          if (typeof val === 'function') return false;
          return val.max;
        });
        if (characterInx !== -1) {
          const rule = rules[characterInx] as RuleObject;
          if (!rule.validator) {
            rule.message = rule.message || t('component.form.maxTip', [rule.max] as Recordable);
          }
        }
        return rules;
      });

      const getComponent = computed(() => {
        const {
          renderComponentContent,
          component,
          field,
          fieldLabel,
          valueField,
          labelField,
          defaultValue,
          defaultLabel,
        } = props.schema;
        // console.log('getComponent', field);

        const { autoSetPlaceHolder, size } = props.formProps;
        // 浏览器自带的输入历史（自动填充）弹层绘制在页面最上层，能盖住下拉面板，这里默认关闭。
        // autocomplete：普通输入框（属性透传到 input）；autoComplete：Select/AutoComplete 等
        // 组件内部的搜索输入框（antdv-select 默认值为 new-password，必须显式覆盖）。
        // 如需某字段保留自动填充，可在 schema.componentProps 中显式指定。
        const propsData: Recordable = {
          // allowClear: true, // 默认不显示清除按钮
          getPopupContainer: () => document.body, //(trigger: Element) => trigger.parentNode,
          autocomplete: 'off',
          autoComplete: 'off',
          'data-form-type': 'other',
          size,
          ...unref(getComponentsProps),
          disabled: unref(getDisable),
        };

        const isCreatePlaceholder = !propsData.disabled && autoSetPlaceHolder;
        // RangePicker place is an array
        if (isCreatePlaceholder && component && component !== 'RangePicker') {
          propsData.placeholder = unref(getComponentsProps)?.placeholder || createPlaceholderMessage(component);
        }
        propsData.codeField = field;

        if (defaultValue && !props.formModel[field]) {
          props.setFormModel(field, defaultValue || '');
        }
        if (defaultLabel && fieldLabel && !props.formModel[fieldLabel]) {
          props.setFormModel(fieldLabel, defaultLabel || '');
        }

        const isCheck = component && ['Switch', 'Checkbox'].includes(component);
        const bindValue: Recordable = {};

        if (field) {
          let value = props.formModel[field];
          if (isString(value) && component === 'RangePicker') {
            const vs = value.split(',');
            if (vs.length > 1) value = [vs[0], vs[1]];
            else value = [vs[0], ''];
          } else if (isString(value) && value === '') {
            value = undefined;
          }
          const fieldName = valueField || (isCheck ? 'checked' : 'value');
          bindValue[fieldName] = value ?? defaultValue;
          bindValue['onUpdate:' + fieldName] = (value: any): void => {
            props.setFormModel(field, value || defaultValue || '');
          };
        }
        if (fieldLabel) {
          const labelFieldName = labelField || 'labelValue';
          bindValue[labelFieldName] = props.formModel[fieldLabel] ?? defaultLabel;
          bindValue['onUpdate:' + labelFieldName] = (value: any): void => {
            props.setFormModel(fieldLabel, value || defaultLabel || '');
          };
          bindValue.labelInValue = true;
        }

        const Comp = componentMap.get(component) as ReturnType<typeof defineComponent>;
        const compAttr: Recordable = {
          ...propsData,
          ...bindValue,
        };

        const renderComp = () => {
          if (!renderComponentContent) {
            return <Comp {...compAttr} />;
          }
          const compSlot = isFunction(renderComponentContent)
            ? { ...renderComponentContent(unref(getValues)) }
            : {
                default: () => renderComponentContent,
              };
          return <Comp {...compAttr}>{compSlot}</Comp>;
        };

        // 兼容 addonBefore 和 addonAfter 属性渲染
        if (compAttr.addonBefore || compAttr.addonAfter) {
          const addonBefore = compAttr.addonBefore;
          const addonAfter = compAttr.addonAfter;
          delete compAttr.addonBefore;
          delete compAttr.addonAfter;
          return (
            <SpaceCompact block>
              {addonBefore && <SpaceAddon>{addonBefore}</SpaceAddon>}
              {renderComp()}
              {addonAfter && <SpaceAddon>{addonAfter}</SpaceAddon>}
            </SpaceCompact>
          );
        }
        return renderComp();
      });

      function renderLabelHelpMessage(colon = false) {
        const { label, helpMessage, helpComponentProps, subLabel } = props.schema;
        if (!label) return;
        const colonText = colon && props.formProps.colon && label != '　' ? '：' : '';
        const renderLabel = subLabel ? (
          <span>
            {label}
            <span class="text-secondary">{subLabel}</span>
            {colonText}
          </span>
        ) : (
          label + colonText
        );
        const getHelpMessage = isFunction(helpMessage) ? helpMessage(unref(getValues)) : helpMessage;
        if (!getHelpMessage || (Array.isArray(getHelpMessage) && getHelpMessage.length === 0)) {
          return renderLabel;
        }
        return (
          <span>
            {renderLabel}
            <BasicHelp placement="top" text={getHelpMessage} {...helpComponentProps} />
          </span>
        );
      }

      const getFormItem = computed(() => {
        const { itemProps, slot, render, label, field, fieldLabel, suffix, component } = props.schema;
        const { labelCol, wrapperCol } = unref(itemLabelWidthProp);
        // console.log('getFormItem', field);

        if (component === 'None') {
          return ''; // 占位符，什么也不输出
        } else if (component === 'Divider' || component === 'FormGroup') {
          const Comp = componentMap.get(component) as ReturnType<typeof defineComponent>;
          // 外层已按 colProps 渲染 Col，这里不再重复包裹，避免多出一层栅格内边距
          // 表单容器宽度传给分组组件，使其按表单大小而非浏览器视口调整标题边距
          return (
            <Comp {...unref(getComponentsProps)} formWidth={props.formProps.formWidth}>
              {renderLabelHelpMessage()}
            </Comp>
          );
        } else {
          const getContent = () => {
            return slot
              ? getSlot(slots, slot, unref(getValues))
              : render
                ? render(unref(getValues))
                : unref(getComponent);
          };

          return (
            <FormItem
              name={field}
              colon={false}
              class={{ 'suffix-item': !!suffix, 'no-label': isEmpty(label) }}
              label={renderLabelHelpMessage(true)}
              rules={unref(getRules)}
              labelCol={labelCol}
              wrapperCol={wrapperCol}
              {...(itemProps as Recordable)}
            >
              {!!suffix ? (
                <div style="display: flex">
                  <div style="flex: 1">{getContent()}</div>
                  <span class="suffix">{isFunction(suffix) ? suffix(unref(getValues)) : suffix}</span>
                </div>
              ) : (
                getContent()
              )}
              {fieldLabel ? <FormItem name={fieldLabel} v-show={false} /> : null}
            </FormItem>
          );
        }
      });

      // 显式开启容器模式时，断点按表单宽度判断；默认仍交给 antd 按视口判断
      const colBreakpoints = [
        { key: 'xs', min: 0 },
        { key: 'sm', min: screenEnum.XS },
        { key: 'md', min: screenEnum.MD },
        { key: 'lg', min: screenEnum.LG },
        { key: 'xl', min: screenEnum.XL },
        { key: 'xxl', min: screenEnum.XXL },
      ];

      // 按表单容器宽度合并响应式列宽：大断点覆盖小断点，结果写成具体 span，避免 antd 再按视口覆盖
      function resolveColPropsByWidth(colProps: Recordable, width: number) {
        const result = { ...colProps };
        // xs 以下强制单列，与自动布局切垂直使用同一阈值
        if (width < screenEnum.XS) {
          colBreakpoints.forEach(({ key }) => delete result[key]);
          return { ...result, span: 24 };
        }
        const resolved: Recordable = {};
        colBreakpoints.forEach(({ key, min }) => {
          if (width >= min && colProps[key] != null) {
            const value = colProps[key];
            if (typeof value === 'number') {
              resolved.span = value;
            } else if (value && typeof value === 'object') {
              Object.assign(resolved, value);
            }
          }
          delete result[key];
        });
        return { ...result, ...resolved, span: resolved.span ?? colProps.span ?? 24 };
      }

      const getColProps = computed(() => {
        const { colProps = {}, component } = props.schema;
        if (!componentMap.has(component)) {
          return null;
        }
        // console.log('getColItem', props.schema.field);

        const { baseColProps = {}, colPropsSource, formWidth } = props.formProps;
        const realColProps = props.colLayout ? { ...baseColProps, ...colProps } : {};
        if (!realColProps.xs) {
          realColProps.xs = 24;
        }
        if (!realColProps.sm) {
          realColProps.sm = realColProps.md || realColProps.xs || 24;
        }
        if (props.colLayout && colPropsSource === 'form' && formWidth != null) {
          return resolveColPropsByWidth(realColProps, formWidth);
        }
        return realColProps;
      });

      const getColContent = computed(() => {
        // console.log('getColContent', props.schema.field);

        const { colSlot, renderColContent } = props.schema;
        return colSlot
          ? getSlot(slots, colSlot, unref(getValues))
          : renderColContent
            ? renderColContent(unref(getValues))
            : unref(getFormItem);
      });

      return () => {
        const colProps = unref(getColProps);
        if (!colProps) {
          return null;
        }

        const { isIfShow, isShow } = unref(getShow);

        return (
          isIfShow && (
            <Col {...colProps} v-show={isShow}>
              {unref(getColContent)}
            </Col>
          )
        );
      };
    },
  });
</script>
