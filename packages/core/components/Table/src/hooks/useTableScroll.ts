import type { BasicTableProps, TableRowSelection, BasicColumn } from '../types/table';
import { Ref, ComputedRef, ref, nextTick } from 'vue';
import { computed, inject, unref, onBeforeUnmount, watch } from 'vue';
import { PageWrapperCssFullHeightKey } from '@jeesite/core/components/Page';
import { getRefElement, getViewportOffset, isCssFullHeightSelectorSupported } from '@jeesite/core/utils/domUtils';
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
  // JS 模式为表格高度；CSS 模式仅作为启用固定表头的 scroll.y 占位值，实际高度由 CSS 控制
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

  // PageWrapper 的全高开关只作为边界变化信号，表格是否进入 CSS 模式由自身开关和边界决定
  const pageWrapperCssFullHeightBoundary = inject(PageWrapperCssFullHeightKey, ref(true));
  // 默认按 CSS 全高处理，挂载后根据表格是否位于稳定高度边界内自动判断
  // （抽屉、弹窗、设计器等独立容器中的表格自动退回 JS 高度计算）
  const inCssFullHeightContainer = ref(true);
  function updateCssFullHeightContainer() {
    const wrapEl = getRefElement(unref(wrapRef)) as HTMLElement | null;
    if (!wrapEl) return;
    // ListSelect 弹窗内的表格由弹窗 flex 布局撑满
    if (wrapEl.closest('.jeesite-listselect')) {
      inCssFullHeightContainer.value = true;
      return;
    }
    const boundaryEl = wrapEl.closest('[data-jeesite-css-height-boundary]') as HTMLElement | null;
    if (boundaryEl) {
      const contentEl = wrapEl.closest('.jeesite-page-wrapper-content');
      inCssFullHeightContainer.value = !contentEl || contentEl === boundaryEl;
      return;
    }
    // 纯表格页面（无 PageWrapper）：表格直接位于路由内容区 > div 内
    const parentEl = wrapEl.parentElement;
    inCssFullHeightContainer.value = !!parentEl && parentEl.matches('.jeesite-layout-content > div');
  }
  const getCssFullHeight = computed(() => {
    const { cssFullHeight } = unref(propsRef);
    return (
      !!cssFullHeight && isCssFullHeightSelectorSupported() && unref(getCanResize) && unref(inCssFullHeightContainer)
    );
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

    // CSS 全高模式由 CSS flex 控制高度，不再执行 JS 高度计算
    if (unref(getCssFullHeight)) return;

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
    let paddingHeight = 4;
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
      const applyEmptyHeight = () => {
        const emptyDataEl = tableEl.querySelector('.ant-empty') as HTMLElement | null;
        if (!emptyDataEl) return;

        // 空数据时给占位节点套上固定容器，避免横向滚动时占位内容被拉伸
        let fixedEl = emptyDataEl.parentElement as HTMLElement | null;
        if (!fixedEl) return;
        if (!fixedEl.classList.contains('ant-table-expanded-row-fixed')) {
          const parentEl = fixedEl;
          fixedEl = document.createElement('div');
          fixedEl.classList.add('ant-table-expanded-row-fixed');
          fixedEl.style.width = `${tableEl.clientWidth - 16}px`;
          fixedEl.style.position = 'sticky';
          fixedEl.style.left = '0';
          fixedEl.style.overflow = 'hidden';
          parentEl.replaceChild(fixedEl, emptyDataEl);
          fixedEl.appendChild(emptyDataEl);
        }
        fixedEl.classList.add('jeesite-empty-fixed');

        const contentEl = tableEl.querySelector('.ant-table-content') as HTMLElement | null;
        // 横向滚动条会占用表体可视高度，需要从表体目标高度中扣除
        const hasScrollBarX = contentEl ? contentEl.scrollWidth > contentEl.clientWidth : false;
        const scrollBarHeight =
          contentEl && hasScrollBarX ? Math.max(contentEl.offsetHeight - contentEl.clientHeight, 0) : 0;
        const tbodyEl = tableEl.querySelector('.ant-table-tbody') as HTMLElement | null;
        // 先量出占位节点自身高度为 0 时的固定占位高度，再倒推出所需内容高度
        emptyDataEl.style.height = '0px';
        const emptyOverhead = tbodyEl ? tbodyEl.getBoundingClientRect().height : 0;
        const emptyHeight = Math.max(height - scrollBarHeight - emptyOverhead, 0);
        // 高度写入固定容器变量，避免表格重渲染清空占位节点内联样式导致首次加载高度闪动
        fixedEl.style.setProperty('--jeesite-empty-height', `${emptyHeight}px`);
        emptyDataEl.style.removeProperty('height');
      };
      applyEmptyHeight();

      // 避免新版antdv-next切换页签后空数据的表格高度未自适应问题
      setTimeout(applyEmptyHeight);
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
    // CSS 全高模式不调度 JS 高度计算
    if (unref(getCssFullHeight)) return;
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

  function clearTableHeightStyle() {
    const tableEl = getRefElement(tableRef);
    const bodyEl = tableEl?.querySelector('.ant-table-body') as HTMLElement | null;
    if (bodyEl) {
      bodyEl.style.height = '';
    }
  }

  watch(
    () => [unref(getCanResize), unref(getCssFullHeight), unref(getDataSourceRef)?.length],
    () => {
      if (unref(getCssFullHeight)) {
        clearTableHeightStyle();
        return;
      }
      scheduleCalcTableHeight();
    },
    { flush: 'post' },
  );

  const tableWidthRef = ref();
  let lastWrapWidth = 0;

  function getTableWidth() {
    const tableEl = getRefElement(tableRef);
    return tableEl ? tableEl.offsetWidth : 0;
  }

  function calcTableWidth() {
    const width = getTableWidth();
    tableWidthRef.value = width ? width - 50 || 600 : 600; // 默认宽度不小于，列中指定的宽度总合
  }

  const handleWrapResize = useDebounceFn(() => {
    const width = getTableWidth();
    // 高度变化由高度计算自身引起，只在宽度真正变化时重算，避免 ResizeObserver 循环
    if (width === lastWrapWidth) {
      return;
    }
    lastWrapWidth = width;
    calcTableWidth();
    // 宽度变化可能触发表格重渲染并清空空数据占位节点，需要重新计算高度恢复占位高度
    scheduleCalcTableHeight();
  }, 100);

  useResizeObserver(wrapRef, handleWrapResize);

  watch(
    pageWrapperCssFullHeightBoundary,
    () => {
      updateCssFullHeightContainer();
      nextTick(updateCssFullHeightContainer);
    },
    { flush: 'post' },
  );

  onMountedOrActivated(() => {
    updateCssFullHeightContainer();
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
    lastWrapWidth = getTableWidth();
    calcTableWidth();
  });

  useWindowSizeFn(() => {
    // 窗口变化时统一重算，边界元素的 ResizeObserver 在浏览器缩放等场景可能不触发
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

  return { getScrollRef, redoHeight, getCssFullHeight };
}
