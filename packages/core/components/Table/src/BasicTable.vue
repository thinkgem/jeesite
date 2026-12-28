<!--
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 * @author Vben、ThinkGem
-->
<template>
  <div
    ref="wrapRef"
    :class="getWrapperClass"
    :style="getWrapperStyle"
    data-jeesite-height-boundary="table"
    :data-jeesite-height="tableBoundaryHeight || undefined"
  >
    <TableHeader v-bind="getHeaderProps" :showSelectionBar="false">
      <template v-if="$slots.tableTitle" #tableTitle>
        <slot name="tableTitle"></slot>
      </template>
      <template v-if="$slots.tableTitle || $slots.toolbar" #toolbar>
        <a-button
          v-if="getProps.useSearchForm"
          :class="{ active: getProps.showSearchForm }"
          @click="handleShowSearchFormToggle()"
        >
          <Icon icon="i-ant-design:filter-outlined" />
          {{ getProps.showSearchForm ? t('common.hideText') : t('common.queryText') }}
        </a-button>
        <slot v-if="$slots.toolbar" name="toolbar"></slot>
      </template>
      <template v-if="$slots.headerTop" #headerTop>
        <slot name="headerTop"></slot>
      </template>
    </TableHeader>
    <slot
      v-if="$slots.searchForm"
      ref="formRef"
      name="searchForm"
      v-bind="getFormProps"
      :tableAction="tableAction"
      @register="registerForm"
      @submit="handleSearchInfoChange"
    ></slot>
    <BasicForm
      v-else-if="getProps.useSearchForm"
      ref="formRef"
      submitOnReset
      v-bind="getFormProps"
      v-show="getProps.showSearchForm"
      :tableAction="tableAction"
      @register="registerForm"
      @submit="handleSearchInfoChange"
      @keypress.enter="handleSearchInfoChange"
      @advanced-change="handleAdvancedChange"
    >
      <template #[replaceFormSlotKey(item)]="data" v-for="item in getFormSlotKeys">
        <slot :name="item" v-bind="data || {}"></slot>
      </template>
    </BasicForm>
    <slot v-if="$slots.tableTop" name="tableTop"></slot>
    <div v-if="showSelectionBar" class="m-3 mt-0">
      <TableSelectionBar :clearSelectedRowKeys="getHeaderProps.clearSelectedRowKeys!" :count="getHeaderProps.count" />
    </div>
    <Table ref="tableRef" v-bind="getBindValues" v-show="getEmptyDataIsShowTable" @change="handleTableChange">
      <template #[item]="data" v-for="item in Object.keys($slots)" :key="item">
        <slot :name="item" v-bind="data || {}"></slot>
      </template>
      <template #headerCell="{ column }">
        <HeaderCell :column="column as any" />
      </template>
      <template #bodyCell="data: any">
        <template v-if="!data.column.customRender">
          <TableAction
            v-if="data.column.slot === 'tableActions'"
            :actions="tableActions.actions ? tableActions.actions(data.record) : undefined"
            :dropDownActions="tableActions.dropDownActions ? tableActions.dropDownActions(data.record) : undefined"
          />
          <DictLabel
            v-else-if="data.column.slot === 'dictLabelColumn'"
            :dictType="data.column.dictType"
            :dictValue="getColumnValue(data)"
            :defaultValue="data.column.defaultValue"
          />
          <slot v-else-if="data.column.slot" :name="data.column.slot" v-bind="getSlotData(data)"></slot>
        </template>
        <template v-else>
          <slot name="bodyCell" v-bind="getSlotData(data)">
            <component :is="getCustomRenderFn(data)" />
          </slot>
        </template>
      </template>
    </Table>
  </div>
</template>
<script lang="ts" setup name="BasicTable">
  import type { BasicTableProps, TableActionType, SizeType, ColumnChangeParam } from './types/table';
  import type { TableRecordable } from '@jeesite/types/record';

  import { ref, computed, unref, toRaw, inject, watch, watchEffect, useSlots, shallowRef, nextTick } from 'vue';
  import { Table, Form } from 'antdv-next';
  import { BasicForm, useForm } from '@jeesite/core/components/Form';
  import { PageWrapperFixedHeightKey } from '@jeesite/core/components/Page';
  import expandIcon from './components/ExpandIcon';
  import HeaderCell from './components/HeaderCell.vue';
  import TableAction from './components/TableAction.vue';
  import TableHeader from './components/TableHeader.vue';
  import { InnerHandlers } from './types/table';
  import { DictLabel } from '@jeesite/core/components/Dict';
  import { Icon } from '@jeesite/core/components/Icon';

  import { useI18n } from '@jeesite/core/hooks/web/useI18n';
  import { usePagination } from './hooks/usePagination';
  import { useColumns } from './hooks/useColumns';
  import { useDataSource } from './hooks/useDataSource';
  import { useLoading } from './hooks/useLoading';
  import { useRowSelection } from './hooks/useRowSelection';
  import { useTableScroll } from './hooks/useTableScroll';
  import { useTableScrollTo } from './hooks/useScrollTo';
  import { useCustomRow } from './hooks/useCustomRow';
  import { useTableStyle } from './hooks/useTableStyle';
  // import { useTableHeader } from './hooks/useTableHeader';
  import { useTableExpand } from './hooks/useTableExpand';
  import { createTableContext } from './hooks/useTableContext';
  import { useTableFooter } from './hooks/useTableFooter';
  import { useTableForm } from './hooks/useTableForm';

  import { omit } from 'lodash-es';
  import { useResizeObserver } from '@vueuse/core';
  import { basicProps } from './props';
  import { isFunction, isArray, isString } from '@jeesite/core/utils/is';
  import { warn } from '@jeesite/core/utils/log';
  import TableSelectionBar from '@jeesite/core/components/Table/src/components/TableSelectionBar.vue';
  import { useAttrs } from '@jeesite/core/hooks/core/useAttrs';
  import { useDebounceFn } from '@vueuse/core';

  // defineOptions({ inheritAttrs: false });

  const props = defineProps(basicProps);
  const emit = defineEmits([
    'fetch-success',
    'fetch-error',
    'selection-change',
    'register',
    'row-click',
    'row-db-click',
    'row-contextmenu',
    'row-mouseenter',
    'row-mouseleave',
    'row-dragstart',
    'row-dragover',
    'row-drop',
    'edit-end',
    'edit-cancel',
    'edit-row-end',
    'edit-change',
    'expanded-rows-change',
    'change',
    'expand',
    'columns-change',
  ]);
  const attrs = useAttrs();
  const slots = useSlots();

  const { t } = useI18n();
  const tableRef = shallowRef<ComponentRef>(null);
  const tableData = ref<TableRecordable[]>([]);

  const wrapRef = shallowRef<ElRef>(null);
  const formRef = shallowRef<InstanceType<typeof BasicForm> | null>(null);
  const innerPropsRef = ref<Partial<BasicTableProps>>();

  const [registerForm, formActions] = useForm();

  const getProps = computed(() => {
    return { ...props, ...unref(innerPropsRef) } as BasicTableProps;
  });

  // const isFixedHeightPage = inject(PageWrapperFixedHeightKey, false);
  // watchEffect(() => {
  //   unref(isFixedHeightPage) &&
  //     props.canResize &&
  //     console.log(
  //       "'canResize' of BasicTable may not work in PageWrapper with 'fixedHeight' (especially in hot updates)",
  //     );
  // });

  const { getLoading, setLoading } = useLoading(getProps);
  const { getPaginationInfo, getPagination, setPagination, setShowPagination, getShowPagination } =
    usePagination(getProps);

  const {
    getRowSelection,
    getRowSelectionRef,
    getSelectRows,
    clearSelectedRowKeys,
    getSelectRowKeys,
    deleteSelectRowByKey,
    setSelectedRowKeys,
  } = useRowSelection(getProps, tableData, emit);

  const getDefaultRowSelection = () => {
    return unref(getProps).defaultRowSelection || getRowSelection();
  };

  const { getExpandOption, expandAll, collapseAll, expandRows, expandCollapse } = useTableExpand(
    getProps,
    tableData,
    formActions.getFieldsValue,
    emit,
    setLoading,
  );

  const {
    getViewColumns,
    getColumns,
    // setCacheColumnsByField,
    setColumns,
    updateColumn,
    updateColumnWidth,
    getColumnsRef,
    getCacheColumns,
    dictTypesRef,
  } = useColumns(getProps, getPaginationInfo);

  const {
    handleTableChange: onTableChange,
    getDataSourceRef,
    getDataSource,
    getDelDataSource,
    getRawDataSource,
    setTableData,
    updateTableDataRecord,
    deleteTableDataRecord,
    insertTableDataRecord,
    findTableDataRecord,
    getRowKey,
    getAutoCreateKey,
    updateTableData,
    reload,
  } = useDataSource(
    getProps,
    dictTypesRef,
    {
      tableData,
      getPaginationInfo,
      setLoading,
      setPagination,
      getFieldsValue: formActions.getFieldsValue,
      clearSelectedRowKeys,
      collapseAll,
      expandCollapse,
    },
    emit,
  );

  function handleTableChange(pagination: any, filters: any, sorter: any, extra: any) {
    onTableChange(pagination, filters, sorter);
    emit('change', pagination, filters, sorter, extra);
    // 解决通过useTable注册onChange时不起作用的问题
    const { onChange } = unref(getProps);
    onChange && isFunction(onChange) && onChange(pagination, filters, sorter, extra);
  }

  function handleTableExpand(expanded: any, record: any) {
    emit('expand', expanded, record);
    // 解决通过useTable注册onExpand时不起作用的问题
    const { onExpand } = unref(getProps);
    onExpand && isFunction(onExpand) && onExpand(expanded, record);
  }

  // 表格自带的列宽调整拖动结束时触发
  function handleResizeColumn(width: number, column: any, columnKey: string | number) {
    updateColumnWidth(columnKey, width);
    // 兼容外部监听 resize-column 事件
    const onResizeColumn = unref(attrs)?.onResizeColumn;
    onResizeColumn && isFunction(onResizeColumn) && onResizeColumn(width, column, columnKey);
  }

  const { getScrollRef, redoHeight, getCssFullHeight } = useTableScroll(
    getProps,
    tableRef,
    getColumnsRef,
    getRowSelectionRef,
    getDataSourceRef,
    wrapRef,
    formRef,
  );

  // 表格自身发布最终高度，供 PageWrapper 同步侧栏高度，不暴露内部 DOM 样式控制权
  const tableBoundaryHeight = ref(0);
  const syncedTableBodies = new WeakSet<HTMLElement>();
  function syncTableHeaderScroll() {
    const el = unref(wrapRef) as HTMLElement | null;
    const bodyEl = el?.querySelector('.ant-table-body') as HTMLElement | null;
    const headerEl = el?.querySelector('.ant-table-header') as HTMLElement | null;
    if (el && bodyEl) {
      el.classList.toggle('hide-scrollbar-y', bodyEl.scrollHeight <= bodyEl.clientHeight);
      el.classList.toggle('hide-scrollbar-x', bodyEl.scrollWidth <= bodyEl.clientWidth);
    }
    if (!bodyEl || !headerEl || syncedTableBodies.has(bodyEl)) return;
    syncedTableBodies.add(bodyEl);
    bodyEl.addEventListener(
      'scroll',
      () => {
        headerEl.scrollLeft = bodyEl.scrollLeft;
      },
      { passive: true },
    );
  }
  watchEffect(() => {
    unref(getDataSourceRef)?.length;
    nextTick(syncTableHeaderScroll);
  });
  useResizeObserver(wrapRef, () => {
    const el = unref(wrapRef) as HTMLElement | null;
    tableBoundaryHeight.value = el?.offsetHeight || 0;
    syncTableHeaderScroll();
  });

  const { scrollTo } = useTableScrollTo(tableRef, getDataSourceRef);

  const { customRow } = useCustomRow(getProps, {
    setSelectedRowKeys,
    getSelectRowKeys,
    clearSelectedRowKeys,
    getAutoCreateKey,
    getDataSourceRef,
    tableRef,
    emit,
  });

  const { getRowClassName } = useTableStyle(getProps, 'jeesite-basic-table');

  const handlers: InnerHandlers = {
    onColumnsChange: (data: ColumnChangeParam[]) => {
      emit('columns-change', data);
      // support useTable
      unref(getProps).onColumnsChange?.(data);
    },
  };

  // const { getHeaderProps } = useTableHeader(getProps, slots, handlers, methods);
  const getHeaderProps = computed(() => {
    const { title, showTableSetting, titleHelpMessage, tableSetting, showSelectionBar } = unref(getProps);
    const hideTitle = !title && !slots.tableTitle && !slots.toolbar && !slots.headerTop && !showTableSetting;
    if (hideTitle && !isString(title)) {
      return { class: 'hidden' };
    }
    return {
      title,
      titleHelpMessage,
      showTableSetting,
      tableSetting,
      onColumnsChange: handlers.onColumnsChange,
      class: 'jeesite-basic-table-header-container',
      showSelectionBar,
      clearSelectedRowKeys,
      count: getSelectRowKeys().length,
    } as Recordable;
  });

  const { getFooterProps } = useTableFooter(getProps, getScrollRef, tableRef, getDataSourceRef);

  const { getFormProps, replaceFormSlotKey, getFormSlotKeys, handleSearchInfoChange } = useTableForm(
    getProps,
    slots,
    reload,
    getLoading,
  );

  const getBindValues = computed(() => {
    let propsData: Recordable = {
      size: 'middle',
      showSorterTooltip: false,
      tableLayout: 'fixed',
      ...attrs,
      ...unref(getProps),
      onRow: customRow,
      scroll: unref(getScrollRef),
      loading: unref(getLoading),
      rowClassName: unref(getRowClassName),
      rowSelection: unref(getRowSelectionRef),
      rowKey: unref(getRowKey),
      columns: toRaw(unref(getViewColumns)),
      pagination: toRaw(unref(getPaginationInfo)),
      dataSource: unref(getDataSourceRef),
      footer: unref(getFooterProps),
      ...unref(getExpandOption),
      onExpand: handleTableExpand,
      // 表格自带的列宽调整（列的 resizable 属性）
      onResizeColumn: handleResizeColumn,
    };
    if (propsData.isTreeTable || slots.expandIcon) {
      propsData.expandIcon = expandIcon(expandCollapse, handleTableExpand, !!slots.expandedRowRender);
    }
    return omit(propsData, ['class', 'onChange', 'title']);
  });

  const tableActions = computed(() => {
    const { actionColumn } = unref(getProps);
    return {
      actions: actionColumn?.actions,
      dropDownActions: actionColumn?.dropDownActions,
    };
  });

  const getWrapperStyle = computed(() => {
    const { minHeight, maxHeight } = unref(getProps);
    const style: Recordable = {};
    // CSS 全高模式下才需要最小/最大高度变量，JS 模式保持原样
    if (!unref(getCssFullHeight)) {
      return style;
    }
    if (minHeight) {
      style['--jeesite-table-min-height'] = `${minHeight}px`;
    }
    if (maxHeight) {
      style['--jeesite-table-max-height'] = `${maxHeight}px`;
    }
    return style;
  });

  const getWrapperClass = computed(() => {
    const values = unref(getProps);
    const resizable = !!values.canResize && !(values.scroll || {}).y;
    // 表格位于 CSS 全高布局容器内且开关开启时启用 CSS 全高，否则走 JS 高度计算
    const cssFullHeight = unref(getCssFullHeight);
    return [
      'jeesite-basic-table',
      attrs.class,
      {
        ['jeesite-basic-table-header-hidden']: getHeaderProps.value.class === 'hidden',
        ['jeesite-basic-table-form-container']: values.useSearchForm,
        ['jeesite-basic-table--inset']: values.inset,
        ['jeesite-basic-table--resize']: resizable,
        ['jeesite-basic-table--css-full-height']: cssFullHeight,
        ['jeesite-basic-table--pagination']: cssFullHeight && unref(getPaginationInfo) !== false,
      },
    ];
  });

  const getEmptyDataIsShowTable = computed(() => {
    const { emptyDataIsShowTable, useSearchForm } = unref(getProps);
    if (emptyDataIsShowTable || !useSearchForm) {
      return true;
    }
    return !!unref(getDataSourceRef).length;
  });

  function setProps(props: Partial<BasicTableProps>) {
    innerPropsRef.value = { ...unref(innerPropsRef), ...props };
  }

  function getColumnValue(data: any) {
    const dataIndex = data.column.dataIndex;
    if (isArray(dataIndex)) {
      return dataIndex.reduce((pre, cur) => {
        return pre[cur];
      }, data.record);
    }
    return data.record[dataIndex];
  }

  function getSlotData(rawData: Recordable) {
    let data = rawData || {};
    if (!data.record) data.record = {};
    if (!data.record.dataMap) data.record.dataMap = {};
    return data;
  }

  function getCustomRenderFn(data: any) {
    const { column, text, record, index } = data;
    if (!column?.customRender) return;
    return () => column.customRender({ value: text, text, record, index, renderIndex: index, column });
  }

  const redoTableHeight = useDebounceFn(redoHeight, 20);

  watch(
    () => unref(getProps).useSearchForm,
    () => {
      redoTableHeight();
    },
  );

  function handleShowSearchFormToggle() {
    const { showSearchForm } = unref(getProps);
    setProps({ showSearchForm: !showSearchForm });
    redoHeight();
  }

  function handleAdvancedChange({ realWidthRef, screenEnum }) {
    // 小屏幕直接隐藏查询窗口
    if (unref(realWidthRef) < screenEnum.SM) {
      setProps({ showSearchForm: false });
    }
    redoHeight();
  }

  function getSize() {
    return unref(getProps).size as SizeType;
  }

  function getTableRef() {
    return tableRef;
  }

  const tableAction: Partial<TableActionType> = {
    reload,
    setProps,
    setLoading,
    getTableRef,
    redoHeight,
    scrollTo,
    getSize,
    emit,

    getColumns,
    getCacheColumns,
    setColumns,
    updateColumn,
    // setCacheColumnsByField,

    getPagination,
    setPagination,
    getShowPagination,
    setShowPagination,

    getDataSource,
    getDelDataSource,
    getRawDataSource,

    setTableData,
    updateTableData,
    updateTableDataRecord,
    deleteTableDataRecord,
    insertTableDataRecord,
    findTableDataRecord,

    getRowSelection,
    getDefaultRowSelection,
    getSelectRows,
    getSelectRowKeys,
    setSelectedRowKeys,
    deleteSelectRowByKey,
    clearSelectedRowKeys,

    expandAll,
    expandRows,
    collapseAll,
    expandCollapse,
  };

  createTableContext({ ...(tableAction as TableActionType), wrapRef, getProps, getBindValues });
  emit('register', tableAction, formActions);

  defineExpose(tableAction);
</script>
<style lang="less">
  // CSS 全高表格的直接父级进入高度传递链（覆盖设计器侧栏等深层容器），原有边界规则优先级更高仍会覆盖
  :where([data-jeesite-css-height-boundary]) :has(> .jeesite-basic-table--css-full-height) {
    display: flex;
    flex-direction: column;
    height: 100%;
    min-height: 0;

    > .jeesite-basic-table--css-full-height {
      flex: 1 1 0;
      min-height: 0;
    }
  }

  // 表格自然高度大于页面最小高度时，内容列按表格高度增长，避免侧栏停在页面最小高度
  [data-jeesite-css-height-boundary] .ant-layout-content:has(> div > .jeesite-basic-table--css-full-height) {
    flex: 1 0 auto;
  }

  // 表格直接作为侧栏布局内容列时，父级 ant-layout 高度为 auto，height: 100% 会算出 0 高度，改由 flex 撑满
  [data-jeesite-css-height-boundary] .ant-layout-content:has(> .jeesite-basic-table--css-full-height) {
    height: auto;
    flex: 1 0 auto;
  }

  // CSS 全高表格所在的高度边界向下传递高度，表格自身负责撑满
  .jeesite-layout-content:has(> div > .jeesite-basic-table--css-full-height),
  [data-jeesite-css-height-boundary]:has(> .jeesite-basic-table--css-full-height),
  [data-jeesite-css-height-boundary]:has(> div > .jeesite-basic-table--css-full-height),
  [data-jeesite-css-height-boundary] .ant-layout-content:has(> div > .jeesite-basic-table--css-full-height),
  [data-jeesite-css-height-boundary] .sidebar-content:has(> .jeesite-basic-table--css-full-height) {
    display: flex;
    flex-direction: column;
    min-height: 0;

    > .jeesite-basic-table--css-full-height {
      flex: 1 0 auto;
    }

    > div:has(> .jeesite-basic-table--css-full-height) {
      display: flex;
      flex-direction: column;
      flex: 1 0 auto;
      min-height: 0;

      > .jeesite-basic-table--css-full-height {
        flex: 1 0 auto;
      }
    }
  }

  // CSS 全高开关开启时由表格自身 CSS flex 撑满可用空间，不依赖外层组件结构
  .jeesite-basic-table.jeesite-basic-table--css-full-height {
    display: flex;
    flex-direction: column;

    // 表格内部各层容器统一按列撑满，保证高度链贯通
    > .ant-table-wrapper,
    > .ant-table-wrapper > .ant-spin,
    > .ant-table-wrapper > .ant-spin-nested-loading,
    > .ant-table-wrapper .ant-spin-nested-loading > .ant-spin-container,
    > .ant-table-wrapper > .ant-spin > .ant-spin-container,
    > .ant-table-wrapper .ant-table,
    > .ant-table-wrapper .ant-table-container {
      flex: 1 1 0;
      display: flex;
      flex-direction: column;
    }

    > .ant-table-wrapper {
      .ant-table-header {
        flex: 0 0 auto;
      }

      .ant-table-body {
        flex: 1 1 0;
        min-height: var(--jeesite-table-min-height, 0px);
        max-height: var(--jeesite-table-max-height, none) !important;
        overflow-y: auto !important;
      }

      .ant-table-content {
        flex: 1 1 0;
        min-height: var(--jeesite-table-min-height, 0px);
        max-height: var(--jeesite-table-max-height, none);
        overflow: auto;
      }

      .ant-table-content > table {
        height: 100%;
      }

      .ant-table-content > table > tbody {
        height: 100%;
      }

      .ant-table-placeholder > td {
        height: 100%;
      }

      .ant-table-placeholder .ant-empty {
        height: 100%;
        width: 100%;
        margin: 0;
        display: flex;
        flex-direction: column;
        align-items: center;
        justify-content: center;
      }

      // 空数据占位在 JS 处理前后保持相同高度和居中位置
      .ant-table-placeholder > td > .ant-table-expanded-row-fixed {
        height: 100%;
        margin: 0 !important;
        padding: 0 !important;
        display: flex;
        align-items: center;
        justify-content: center;

        > .ant-empty {
          flex: 1 1 0;
          width: 100%;
          height: 100%;
          margin: 0;
          display: flex;
          flex-direction: column;
          align-items: center;
          justify-content: center;
        }
      }

      .ant-pagination.ant-table-pagination {
        flex: 0 0 auto;
        display: flex !important;
      }
    }

    // 表体无纵向滚动时，去掉表头滚动条占位列并还原固定列偏移，保证表头与表行对齐
    &.hide-scrollbar-y .ant-table-header {
      .ant-table-cell-scrollbar {
        display: none;
      }

      .ant-table-thead th.ant-table-cell-fix-end:not(.ant-table-cell-scrollbar) {
        inset-inline-end: 0 !important;
      }
    }

    // 分页尚未渲染时先预留分页高度，分页渲染后由分页自身占位，避免表格高度跳动
    &.jeesite-basic-table--pagination > .ant-table-wrapper::after {
      content: '';
      flex: 0 0 34px;
    }

    &.jeesite-basic-table--pagination > .ant-table-wrapper:has(.ant-pagination)::after {
      content: none;
    }
  }

  .jeesite-basic-table {
    max-width: 100%;
    background-color: @component-background;
    border-radius: 10px;

    a,
    .ant-btn-link {
      color: @primary-color;
    }

    .ant-table-wrapper {
      padding: 0 6px 6px;
      background-color: @component-background;
      border-radius: 10px;

      // 空数据占位高度写入固定容器变量，避免表格重渲染清空内联样式导致首次加载高度闪动
      .ant-table-expanded-row-fixed.jeesite-empty-fixed > .ant-empty {
        height: var(--jeesite-empty-height, auto);
      }

      // 修复：未启用 sticky 时 --columns-count 未定义，拖拽代理线的层级（默认 4）
      // 会低于锁定列的层级（calc(var(--z-offset-reverse) + 2)，随列数增大），导致拖到锁定列上时看不见
      .ant-table-resize-proxy {
        z-index: calc(var(--columns-count, 0) * 2 + 999) !important;
      }

      .ant-table {
        .ant-table-container {
          border-bottom-left-radius: 8px !important;
          border-bottom-right-radius: 8px !important;
          border: 1px solid @table-border-color !important;

          .ant-table-thead > tr > th {
            font-weight: normal;
          }

          .ant-table-thead .ant-table-resize-handle {
            width: calc(var(--ant-line-width) * 5);
          }
        }

        .ant-table-title {
          min-height: 40px;
          padding: 6px 0 8px !important;
          border: none !important;
        }

        .ant-table-column-sorter {
          margin: 0 -2px 0 -5px;
        }

        .ant-table-filter-column {
          .ant-table-column-sorter {
            margin: 0 -2px 0 -1px;
          }

          .ant-table-filter-trigger {
            margin-right: -8px;
            margin-left: 0;
          }
        }

        .ant-table-cell-ellipsis {
          &.ant-table-cell-fix-left-last,
          &.ant-table-cell-fix-right-first {
            overflow: hidden;
          }
        }

        td.ant-table-cell-fix-left,
        td.ant-table-cell-fix-right {
          .jeesite-basic-arrow {
            vertical-align: middle;
          }

          .ant-table-cell-content {
            margin-left: 3px;
            display: inline-block;
            vertical-align: middle;
          }
        }
      }

      .jeesite-basic-table-row__striped {
        td,
        td.ant-table-cell-fix-left,
        td.ant-table-cell-fix-right {
          background-color: @content-bg-striped;

          .ant-table-cell-content {
            width: auto;
          }
        }
      }

      .ant-table-tbody > tr {
        &:hover > td.ant-table-cell-row-hover {
          background-color: lighten(@primary-color, 43%); // #f3f5fe
        }

        &.ant-table-row-selected,
        &.ant-table-row-selected:hover {
          td,
          td.ant-table-cell-fix-left,
          td.ant-table-cell-fix-right {
            background-color: lighten(@primary-color, 41%);
          }
        }
      }

      .ant-pagination.ant-table-pagination {
        transition: all 0.3s;
        margin: 10px 0 0;
        display: none;

        &.ant-pagination-mini {
          .ant-pagination-prev,
          .ant-pagination-next {
            line-height: 23px;
          }
          //.ant-pagination-item {
          //  line-height: 20px;
          //}

          .ant-pagination-options-quick-jumper {
            input {
              width: 42px;
            }
          }

          .ant-select {
            margin-left: 5px;

            .ant-select-arrow {
              right: 8px;
            }

            .ant-select-selection-item {
              padding-right: 18px;
            }
          }
        }
      }

      //.ant-table-placeholder {
      //  .ant-empty-normal {
      //    margin: 10px;
      //  }
      //}

      //.ant-table-row-expand-icon {
      //  margin-left: 7px;
      //}

      tr.dragover {
        &-top td {
          border-top: 2px solid rgb(22 119 255 / 30%) !important;
          border-top-left-radius: 0 !important;
          border-top-right-radius: 0 !important;
        }

        &-bottom td {
          border-bottom: 2px solid rgb(22 119 255 / 30%) !important;
          border-bottom-left-radius: 0 !important;
          border-bottom-right-radius: 0 !important;
        }
      }
    }

    &-header-container {
      color: fade(@text-color-base, 75);
      padding: 5px 2px 5px 7px;
      border-radius: 5px;
      min-height: 44px;
    }

    &-form-container {
      // padding: 15px 15px 0 15px;

      .ant-form {
        // 左右内边距与表单栅格 gutter(24/2) 一致，避免负边距溢出内容区触发 PageWrapper 横向滚动
        padding: 12px 12px 6px;
        background-color: @component-background;
        // border-radius: 5px;
        border-top: 1px solid @table-border-color !important;
        margin-bottom: 0;
      }
    }

    &-header-hidden {
      .ant-form {
        padding-top: 0;
        border-top: 0 !important;
      }
    }

    .ant-tag {
      margin-right: 0;
    }

    // .ant-table {
    //   width: 100%;
    //   overflow-x: hidden;

    //   &-title {
    //     display: flex;
    //     padding: 8px 6px;
    //     border-bottom: none;
    //     justify-content: space-between;
    //     align-items: center;
    //   }

    //   &-tbody > tr > td.ant-table-column-sort {
    //     background-color: @content-bg-striped;
    //   }

    //   //.ant-table-tbody > tr.ant-table-row-selected td {
    //   //background-color: fade(@primary-color, 8%) !important;
    //   //}
    // }

    // 选择列为 0 的时候，不显示选择列
    .ant-table-selection-column {
      overflow: hidden;
    }

    .ant-table-footer {
      padding: 0;

      .ant-table-wrapper {
        padding: 0;
      }

      table {
        border: none !important;
      }

      .ant-table-body {
        overflow-x: hidden !important;
        //  overflow-y: scroll !important;
      }

      td {
        padding: 12px 8px;
      }
    }

    &--inset {
      .ant-table-wrapper {
        padding: 0;
      }

      .ant-table-placeholder {
        padding: 10px;

        .ant-empty-normal {
          margin: 0;

          .ant-empty-image {
            display: none;
          }

          .ant-empty-description {
            padding: 0;
            margin: 0;
          }
        }
      }

      .ant-table-wrapper .ant-table {
        &.ant-table-small {
          > .ant-table-container {
            > .ant-table-content,
            > .ant-table-body {
              > table > tbody > tr > td {
                > .ant-table-expanded-row-fixed {
                  margin: -15px -9px;
                }
              }
            }
          }
        }
      }

      textarea.ant-input {
        min-height: 32px;
        height: 32px;

        &-sm {
          min-height: 24px;
          height: 24px;
        }
      }
    }
  }

  html[data-theme='dark'] {
    .jeesite-basic-table {
      //a,
      //.ant-btn-link {
      //  color: #42a4e0;
      //}

      .ant-table {
        &-tbody > tr > td.ant-table-column-sort {
          background-color: #1e1e1e;
        }

        .ant-table-tbody > tr {
          &:hover > td.ant-table-cell-row-hover {
            background-color: #262626;
          }

          &.ant-table-row-selected,
          &.ant-table-row-selected:hover {
            td,
            td.ant-table-cell-fix-left,
            td.ant-table-cell-fix-right {
              background-color: #2c2c2c;
            }
          }
        }
      }

      &-header-container {
        color: rgb(255 255 255 / 75%);
      }

      &-header-hidden {
        .ant-form {
          border-top: 0 !important;
        }
      }
    }
  }
</style>
