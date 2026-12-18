import type { BasicTableProps, TableRowSelection, BasicColumn } from '../types/table';
import { Ref, ComputedRef, ref } from 'vue';
import { computed, unref, onBeforeUnmount, watch } from 'vue';
import { getRefElement, getViewportOffset } from '@jeesite/core/utils/domUtils';
import { isBoolean } from '@jeesite/core/utils/is';
import { useWindowSizeFn } from '@jeesite/core/hooks/event/useWindowSizeFn';
import { useModalContext } from '@jeesite/core/components/Modal';
import { onMountedOrActivated } from '@jeesite/core/hooks/core/onMountedOrActivated';
import { useDebounceFn, useResizeObserver } from '@vueuse/core';
import { useScroll } from '@jeesite/core/hooks/event/useScroll';

export function useTableScroll(
  propsRef: ComputedRef<BasicTableProps>,
  tableRef: Ref<ComponentRef>,
  columnsRef: Ref<BasicColumn[]>,
  rowSelectionRef: ComputedRef<TableRowSelection | null>,
  getDataSourceRef: Ref<Recordable[]>,
  wrapRef: Ref<ElRef>,
  formRef: Ref<ComponentRef>,
) {
  const tableHeightRef = ref<number | string | undefined>(167);
  const heightBoundaryRef = ref<HTMLElement | null>(null);
  let heightBoundarySize = '';
  const TABLE_HEIGHT_TOLERANCE = 15;
  let suppressResizeUntil = 0;
  const modalFn = useModalContext();

  function setHeightBoundary(el: HTMLElement | null) {
    heightBoundaryRef.value = el;
    heightBoundarySize = el ? `${el.clientWidth}x${el.clientHeight}` : '';
  }

  const getCanResize = computed(() => {
    const { canResize, scroll } = unref(propsRef);
    return canResize && !(scroll || {}).y;
  });

  const tableScrollRef = ref();
  const { refY: tableScrollRefY } = useScroll(tableScrollRef);

  function updateScrollBarClass(tableEl: HTMLElement, bodyEl: HTMLElement) {
    tableEl.classList.toggle('hide-scrollbar-y', bodyEl.scrollHeight <= bodyEl.clientHeight);
    tableEl.classList.toggle('hide-scrollbar-x', bodyEl.scrollWidth <= bodyEl.clientWidth);
  }

  function calcTableHeight() {
    const { resizeHeightOffset, pagination, maxHeight, minHeight, isCanResizeParent, useSearchForm } = unref(propsRef);
    const tableData = unref(getDataSourceRef);

    const tableEl = getRefElement(tableRef);
    if (!tableEl || !tableEl.isConnected) return;

    const bodyEl = tableEl.querySelector('.ant-table-body') as HTMLElement;
    if (bodyEl) {
      tableScrollRef.value = bodyEl;
    }

    // if (!unref(getCanResize) || !unref(tableData) || tableData.length === 0) return;
    if (!unref(getCanResize)) {
      if (bodyEl) {
        bodyEl.style.height = 'unset';
        updateScrollBarClass(tableEl, bodyEl);
      }
      return;
    }

    // Add a delay to get the correct bottomIncludeBody paginationHeight footerHeight headerHeight
    const headEl = tableEl.querySelector('.ant-table-thead') as HTMLElement;
    if (!headEl) return;

    // 测量前先清空表体高度，避免旧高度或自然高度产生纵向滚动条影响宽度和表单布局
    if (bodyEl) {
      bodyEl.style.height = '0px';
    }
    document.body.scrollTop = document.documentElement.scrollTop = 0;

    // Table height from bottom height-custom offset
    let paddingHeight = 9;
    if (tableEl.closest('.jeesite-layout-content')) {
      paddingHeight += 11;
    }

    // Pagination height
    let paginationHeight = 2;
    const paginationEl = tableEl.querySelector('.ant-pagination') as HTMLElement;
    if (paginationEl) {
      paginationEl.style.display = 'flex';
      paginationHeight += paginationEl.offsetHeight || 0;
    } else {
      paginationHeight = -8;
    }

    // Footer height
    let footerHeight = 0;
    if (!isBoolean(pagination)) {
      const footerEl = tableEl.querySelector('.ant-table-footer') as HTMLElement;
      if (footerEl) {
        footerHeight += footerEl.offsetHeight || 0;
      }
    }

    // Summary height
    const summaryEl = tableEl.querySelector('.ant-table-summary') as HTMLElement;
    if (summaryEl) {
      footerHeight += summaryEl.offsetHeight || 0;
    }

    // Header height
    let headerHeight = 0;
    if (headEl) {
      headerHeight = (headEl as HTMLElement).offsetHeight;
    }

    // Title height
    const wrapEl = getRefElement(unref(wrapRef));
    const titleHeight =
      (wrapEl?.querySelector('.jeesite-basic-table-header-container') as HTMLElement)?.offsetHeight ?? 0;

    // Table height
    let bottomIncludeBody = 0;
    let titleIncluded = false;
    if (wrapEl && isCanResizeParent) {
      setHeightBoundary(wrapEl);
      const tablePadding = 12;
      const formMargin = 16;
      let paginationMargin = 10;
      const wrapHeight = wrapEl.offsetHeight;
      let formHeight = getRefElement(unref(formRef))?.offsetHeight ?? 0;
      if (formHeight) {
        formHeight += formMargin;
      }
      if (isBoolean(pagination) && !pagination) {
        paginationMargin = 0;
      }
      if (isBoolean(useSearchForm) && !useSearchForm) {
        paddingHeight = 0;
      }
      bottomIncludeBody = wrapHeight - formHeight - titleHeight - tablePadding - paginationMargin;
      titleIncluded = true;
    } else {
      // 普通页面按 jeesite-layout-content 底边计算；弹窗、抽屉等独立滚动容器按最近的 scrollbar__wrap 计算
      const layoutContentEl = headEl.closest('.jeesite-layout-content') as HTMLElement | null;
      const scrollWrapEl = layoutContentEl ? null : (headEl.closest('.scrollbar__wrap') as HTMLElement | null);
      const boundaryEl = layoutContentEl ?? scrollWrapEl;
      if (boundaryEl) {
        setHeightBoundary(boundaryEl);
        const style = getComputedStyle(boundaryEl);
        const paddingBottom = Number.parseFloat(style.paddingBottom) || 0;
        const borderBottom = Number.parseFloat(style.borderBottomWidth) || 0;
        const boundaryBottom = boundaryEl.getBoundingClientRect().bottom - paddingBottom - borderBottom;
        bottomIncludeBody = boundaryBottom - headEl.getBoundingClientRect().top - (layoutContentEl ? 0 : 8);
      } else {
        setHeightBoundary(null);
        bottomIncludeBody = getViewportOffset(headEl).bottomIncludeBody;
      }
    }
    let height =
      bottomIncludeBody - (resizeHeightOffset || 0) - paddingHeight - paginationHeight - footerHeight - headerHeight;
    if (minHeight && height < minHeight) {
      height = minHeight;
    }
    height = (height > maxHeight! ? (maxHeight as number) : height) ?? height;
    height = Math.round(height);

    // 高度差在容差内时沿用原高度，避免表格高度微小变化引起的反复布局
    const currentHeight = Number(tableHeightRef.value) || 0;
    const heightUnchanged = Math.abs(currentHeight - height) <= TABLE_HEIGHT_TOLERANCE;
    if (heightUnchanged) {
      height = currentHeight;
    } else {
      // Set table height
      tableHeightRef.value = height;
      // Solve the problem of modal adaptive height calculation when the form is placed in the modal
      modalFn?.redoModalHeight?.();
      // 表格高度写入后，短时间内忽略边界变化回调，避免表格撑大容器后再次触发自身重算
      suppressResizeUntil = performance.now() + 100;
    }

    // Set body height
    if (bodyEl) {
      bodyEl.style.height = `${height}px`;
      bodyEl.scrollTop = tableScrollRefY.value;
      updateScrollBarClass(tableEl, bodyEl);
    }

    // Set empty data height
    if (!tableData || tableData.length === 0) {
      const emptyDataEl = tableEl.querySelector('.ant-empty') as HTMLElement;
      if (!emptyDataEl) return;

      const contentEl = tableEl.querySelector('.ant-table-content') as HTMLElement;
      const hasScrollBarX = contentEl ? contentEl.scrollWidth > contentEl.clientWidth : false;
      const emptyOffset = (titleIncluded ? 0 : titleHeight) + (hasScrollBarX ? 10 : 0) + 55;
      emptyDataEl.style.height = `${height - emptyOffset}px`;

      const td = emptyDataEl.parentElement as HTMLElement;
      if (!td.classList.contains('ant-table-expanded-row-fixed')) {
        const fixedEl = document.createElement('div');
        fixedEl.classList.add('ant-table-expanded-row-fixed');
        fixedEl.style.width = `${tableEl.clientWidth - 16}px`;
        fixedEl.style.position = 'sticky';
        fixedEl.style.left = '0';
        fixedEl.style.overflow = 'hidden';
        td.replaceChild(fixedEl, emptyDataEl);
        fixedEl.appendChild(emptyDataEl);
      }

      // 避免新版antdv-next切换页签后空数据的表格高度未自适应问题
      setTimeout(() => {
        const emptyDataEl = tableEl.querySelector('.ant-empty') as HTMLElement;
        if (!emptyDataEl) return;

        emptyDataEl.style.height = `${height - emptyOffset}px`;
      });
    }
  }

  let heightTimerId = 0;
  let heightFrameId = 0;
  let activationFrameId = 0;
  let heightMounted = false;
  function calcTableHeightInFrame() {
    if (heightFrameId) return;
    heightFrameId = requestAnimationFrame(() => {
      heightFrameId = 0;
      calcTableHeight();
    });
  }
  // 已有待执行任务时合并本次变化；静默期内延迟到静默期结束后再计算，否则立即在下一帧计算
  function scheduleCalcTableHeight() {
    if (heightTimerId || heightFrameId) return;
    const remaining = suppressResizeUntil - performance.now();
    if (remaining > 0) {
      heightTimerId = window.setTimeout(() => {
        heightTimerId = 0;
        scheduleCalcTableHeight();
      }, remaining + 16);
    } else {
      calcTableHeightInFrame();
    }
  }
  onBeforeUnmount(() => {
    if (heightTimerId) {
      clearTimeout(heightTimerId);
    }
    if (heightFrameId) {
      cancelAnimationFrame(heightFrameId);
    }
    if (activationFrameId) {
      cancelAnimationFrame(activationFrameId);
    }
  });

  // 边界尺寸变化时重算，尺寸未变化（如初次观察通知）直接忽略
  function handleHeightBoundaryResize() {
    const el = heightBoundaryRef.value;
    if (!el) return;
    const size = `${el.clientWidth}x${el.clientHeight}`;
    if (size === heightBoundarySize) return;
    heightBoundarySize = size;
    scheduleCalcTableHeight();
  }
  useResizeObserver(heightBoundaryRef, handleHeightBoundaryResize);

  function redoHeight() {
    scheduleCalcTableHeight();
  }

  watch(
    () => [unref(getCanResize), unref(getDataSourceRef)?.length],
    () => {
      scheduleCalcTableHeight();
    },
    { flush: 'post' },
  );

  const tableWidthRef = ref();

  function calcTableWidth() {
    const tableEl = getRefElement(tableRef);
    tableWidthRef.value = tableEl ? tableEl.offsetWidth - 50 || 600 : 600; // 默认宽度不小于，列中指定的宽度总合
  }

  useResizeObserver(wrapRef, useDebounceFn(calcTableWidth, 100));

  onMountedOrActivated(() => {
    if (heightMounted) {
      // 页签重新激活时等一帧，让 KeepAlive 激活后的布局和表单宽度更新完成
      if (activationFrameId) {
        cancelAnimationFrame(activationFrameId);
      }
      activationFrameId = requestAnimationFrame(() => {
        activationFrameId = 0;
        scheduleCalcTableHeight();
      });
    } else {
      heightMounted = true;
      scheduleCalcTableHeight();
    }
    calcTableWidth();
  });

  useWindowSizeFn(() => {
    // 有有效边界元素时由其自身的 ResizeObserver 负责重算，这里只做无边界元素时的兜底
    if (heightBoundaryRef.value?.isConnected) {
      return;
    }
    scheduleCalcTableHeight();
    calcTableWidth();
  }, 200);

  const getScrollRef: ComputedRef<any> = computed(() => {
    let width = 0;
    // if (unref(rowSelectionRef)) {
    //   width += 60;
    // }

    const columns = unref(columnsRef).filter((item) => !item.defaultHidden);
    // let unsetWidthColumnSize = 0;
    columns.forEach((item) => {
      if (item.width) width += Number.parseFloat(item.width as string);
      // else unsetWidthColumnSize += 1;
    });

    // if (unsetWidthColumnSize !== 0) {
    //   width += unsetWidthColumnSize * 50;
    // }

    const tableWidth = tableWidthRef.value;
    const { canResize, scroll } = unref(propsRef);
    const canScrollX = tableWidth <= 0 || width <= 0 || tableWidth > width;
    const tableData = unref(getDataSourceRef);
    return {
      x: canScrollX ? (canResize ? tableWidth : undefined) : tableWidth,
      y: canResize && tableData && tableData.length > 0 ? unref(tableHeightRef) : undefined,
      scrollToFirstRowOnChange: true,
      ...scroll,
    };
  });

  return { getScrollRef, redoHeight };
}
