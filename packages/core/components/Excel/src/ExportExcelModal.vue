<template>
  <BasicModal v-bind="$attrs" :title="t('component.excel.exportModalTitle')" @ok="handleOk" @register="registerModal">
    <BasicForm :labelWidth="100" :schemas="schemas" :showActionButtonGroup="false" />
  </BasicModal>
</template>
<script lang="ts" setup name="ExportExcelModal">
  import type { ExportModalResult } from './typing';
  import { BasicModal, useModalInner } from '@jeesite/core/components/Modal';
  import { FormSchema, useBasicForm } from '@jeesite/core/components/Form';

  import { useI18n } from '@jeesite/core/hooks/web/useI18n';

  const { t } = useI18n();

  const emit = defineEmits(['success', 'register']);

  const schemas: FormSchema[] = [
    {
      field: 'filename',
      component: 'Input',
      label: t('component.excel.fileName'),
      rules: [{ required: true }],
    },
    {
      field: 'bookType',
      component: 'Select',
      label: t('component.excel.fileType'),
      defaultValue: 'xlsx',
      rules: [{ required: true }],
      componentProps: {
        options: [
          {
            label: 'xlsx',
            value: 'xlsx',
            key: 'xlsx',
          },
          {
            label: 'html',
            value: 'html',
            key: 'html',
          },
          {
            label: 'csv',
            value: 'csv',
            key: 'csv',
          },
          {
            label: 'txt',
            value: 'txt',
            key: 'txt',
          },
        ],
      },
    },
  ];

  const [BasicForm, { validateFields }] = useBasicForm();
  const [registerModal, { closeModal }] = useModalInner();

  async function handleOk() {
    const res = (await validateFields()) as ExportModalResult;
    const { filename, bookType } = res;
    emit('success', {
      filename: `${filename.split('.').shift()}.${bookType}`,
      bookType,
    });
    closeModal();
  }
</script>
