<!--
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 * @author ThinkGem
-->
<template>
  <div>
    <BasicTable />
  </div>
</template>
<script lang="ts" setup>
  import { Ref } from 'vue';
  import { useI18n } from '@jeesite/core/hooks/web/useI18n';
  import { useBasicTable } from '@jeesite/core/components/Table';
  import { TreeDataModel } from '@jeesite/core/api/model/baseModel';
  import { roleTreeData } from '@jeesite/core/api/sys';

  const { t } = useI18n('sys.empUser');

  const [BasicTable, tableAction] = useBasicTable<TreeDataModel>({
    columns: [
      {
        title: t('角色名称'),
        dataIndex: 'name',
        width: 260,
        align: 'center',
      },
      {
        title: t('角色编码'),
        dataIndex: 'id',
        width: 260,
        align: 'center',
      },
    ],
    rowSelection: { type: 'checkbox' },
    pagination: false,
    bordered: true,
    size: 'small',
    inset: true,
  });

  async function getSelectRowKeyString(data: Recordable): Promise<Recordable> {
    data.userRoleString = tableAction.getSelectRowKeys().join(',');
    return data.userRoleString;
  }

  async function setTableData(data: Recordable, ctrlPermi: Ref<string>) {
    const dataSource = await roleTreeData({
      userType: 'employee',
      ctrlPermi: ctrlPermi.value,
    });
    await tableAction.setTableData(dataSource || []);
    tableAction.setSelectedRowKeys(data.roleList?.map((item) => item.id) || []);
  }

  function clearTableData() {
    tableAction.setTableData([]);
    tableAction.setSelectedRowKeys([]);
  }

  defineExpose({
    getSelectRowKeyString,
    setTableData,
    clearTableData,
  });
</script>
