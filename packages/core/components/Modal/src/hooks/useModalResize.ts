/**
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 * @author ThinkGem
 */
import type { Ref } from 'vue';

import { onBeforeUnmount, unref, watchEffect } from 'vue';

import { useTimeoutFn } from '@jeesite/core/hooks/core/useTimeout';

export interface UseModalResizeContext {
  open: Ref<boolean>;
  // 是否允许拖拽改变大小
  resizable: Ref<boolean>;
  // 是否垂直居中（居中时高度增量上下均分，鼠标位移需换算）
  centered: Ref<boolean>;
  // 当前弹窗的唯一标识（拼到 wrapClassName 上，避免多个弹窗互相干扰）
  marker: string;
}

// 拖拽缩放的最小尺寸
const MIN_WIDTH = 360;
const MIN_HEIGHT = 240;
const MIN_BODY_HEIGHT = 80;
// 距离可视区域边缘的留白（左右/上下各一份）
const VIEWPORT_GAP = 0;

// 把值夹取到 [min, max]；窗口过小导致 max < min 时，仍保证不小于 min
function clamp(value: number, min: number, max: number) {
  return Math.min(Math.max(value, min), Math.max(min, max));
}

// 缩放方向：四条边缘 + 原有右下角
type ResizeDirection = 'top' | 'right' | 'bottom' | 'left' | 'bottom-right';
const RESIZE_DIRECTIONS: ResizeDirection[] = ['top', 'right', 'bottom', 'left', 'bottom-right'];
const RESIZER_CLASS = 'jeesite-modal-resizer';

/**
 * 弹窗边缘及右下角拖拽改变大小
 * 与 useModalDragMove 一样直接操作 antd 弹窗 DOM：
 * 宽度写在 .ant-modal 上，高度写在 .ant-modal-body 上，并解除 ModalWrapper 的 maxHeight 限制，
 * 使内容（ScrollContainer）随弹窗一起伸缩
 */
export function useModalResize(context: UseModalResizeContext) {
  let modalEl: HTMLElement | null = null;
  let handleEls: HTMLElement[] = [];
  // 拖拽中卸载/解绑时清理 window 上的监听，避免缩放状态残留
  let cleanupDrag: (() => void) | null = null;

  function getModalEl(): HTMLElement | null {
    const wrap = document.querySelector(`.ant-modal-wrap.${context.marker}`) as HTMLElement | null;
    if (!wrap || wrap.style.display === 'none') {
      return null;
    }
    return wrap.querySelector('.ant-modal') as HTMLElement | null;
  }

  function unbind() {
    cleanupDrag?.();
    cleanupDrag = null;
    handleEls.forEach((handle) => {
      handle.removeEventListener('pointerdown', handlePointerDown);
      handle.remove();
    });
    handleEls = [];
    modalEl = null;
  }

  let retryTimer: number | undefined;

  function clearRetry() {
    if (retryTimer) {
      window.clearTimeout(retryTimer);
      retryTimer = undefined;
    }
  }

  function bind(retry = 0) {
    if (!unref(context.open) || !unref(context.resizable)) {
      return;
    }
    const modal = getModalEl();
    if (!modal) {
      // 弹窗 DOM 可能还没渲染完或仍在过渡中，有限次重试，避免句柄偶发不出现
      if (retry < 10) {
        clearRetry();
        retryTimer = window.setTimeout(() => bind(retry + 1), 50);
      }
      return;
    }
    clearRetry();
    // 已绑定且 DOM 未重建时无需重复处理
    if (modalEl === modal && handleEls.length && handleEls.every((handle) => handle.parentElement === modal)) {
      return;
    }
    unbind();
    modalEl = modal;
    handleEls = RESIZE_DIRECTIONS.map((direction) => {
      const handle = document.createElement('div');
      handle.className = `${RESIZER_CLASS} ${RESIZER_CLASS}--${direction}`;
      handle.dataset.resizeDirection = direction;
      modal.appendChild(handle);
      handle.addEventListener('pointerdown', handlePointerDown);
      return handle;
    });
  }

  function handlePointerDown(event: PointerEvent) {
    const handle = event.currentTarget as HTMLElement | null;
    const direction = handle?.dataset.resizeDirection as ResizeDirection | undefined;
    const modal = modalEl;
    if (!modal || !direction || cleanupDrag || (event.button !== 0 && event.pointerType === 'mouse')) {
      return;
    }
    event.preventDefault();
    event.stopPropagation();
    // 指针捕获：鼠标拖出浏览器窗口后再松开也能收到 pointerup，避免拖拽状态残留
    try {
      handle?.setPointerCapture?.(event.pointerId);
    } catch {
      // 忽略不支持或已被释放的捕获
    }
    const startX = event.clientX;
    const startY = event.clientY;
    const rect = modal.getBoundingClientRect();
    // 弹窗容器：自定义 getContainer 时可能比窗口小，以它为准计算可用区域
    const wrap = modal.parentElement as HTMLElement | null;
    const body = modal.querySelector('.ant-modal-body') as HTMLElement | null;
    // 头部、底部等固定高度，缩放时保持不变
    const fixedHeight = rect.height - (body?.offsetHeight || 0);
    const centeredY = unref(context.centered);
    // 记录按下时的内联定位；未设置过 left/top 时不能写 0px，否则会覆盖 antd 的居中/顶部定位
    const initialLeft = modal.style.left;
    const initialTop = modal.style.top;
    const startLeft = Number.parseFloat(initialLeft) || 0;
    const startTop = Number.parseFloat(initialTop) || 0;
    // baseLeft/baseTop 是本次缩放应写入的定位，keepInView 产生的修正值在下一帧继续带上
    let baseLeft = startLeft;
    let baseTop = startTop;

    function applyOffset(prop: 'left' | 'top', value: number, initial: string) {
      if (!initial && value === 0) {
        modal!.style.removeProperty(prop);
      } else {
        modal!.style[prop] = `${value}px`;
      }
    }

    const handlePointerMove = (moveEvent: PointerEvent) => {
      // 鼠标在窗口外松开时浏览器可能收不到 pointerup，这里用按键状态兜底结束拖拽
      if (moveEvent.pointerType === 'mouse' && moveEvent.buttons === 0) {
        handlePointerUp();
        return;
      }
      const pointerX = moveEvent.clientX - startX;
      const pointerY = moveEvent.clientY - startY;
      // 尺寸夹取到 [最小尺寸, 容器可用尺寸 - 两侧留白]，超出后靠下方 keepInView 也救不回来
      const availWidth = (wrap?.clientWidth || window.innerWidth) - VIEWPORT_GAP * 2;
      const availHeight = (wrap?.clientHeight || window.innerHeight) - VIEWPORT_GAP * 2;
      let width = rect.width;
      let height = rect.height;
      let leftOffset = 0;
      let topOffset = 0;

      if (direction === 'bottom-right') {
        // 原有行为：居中布局的宽高增量由两侧/上下均分，鼠标位移 ×2 句柄才会跟手
        width = clamp(rect.width + pointerX * 2, MIN_WIDTH, availWidth);
        height = clamp(rect.height + pointerY * (centeredY ? 2 : 1), MIN_HEIGHT, availHeight);
      } else {
        if (direction === 'right' || direction === 'left') {
          const rawWidth = direction === 'right' ? rect.width + pointerX : rect.width - pointerX;
          width = clamp(rawWidth, MIN_WIDTH, availWidth);
          const appliedWidth = width - rect.width;
          // 水平方向始终由 margin:auto 居中，宽度变化会向左右各扩展一半。
          // 右/左边缘拖拽分别反向补偿半个增量，使对侧边缘保持不动、拖拽侧跟住鼠标
          leftOffset = direction === 'right' ? appliedWidth / 2 : -appliedWidth / 2;
        }
        if (direction === 'bottom' || direction === 'top') {
          const rawHeight = direction === 'bottom' ? rect.height + pointerY : rect.height - pointerY;
          height = clamp(rawHeight, MIN_HEIGHT, availHeight);
          const appliedHeight = height - rect.height;
          // 垂直居中时高度变化由上下均分；未居中时高度只向下扩展
          if (direction === 'bottom') {
            topOffset = centeredY ? appliedHeight / 2 : 0;
          } else {
            topOffset = centeredY ? -appliedHeight / 2 : -appliedHeight;
          }
        }
      }

      // 叠加 keepInView 上次产生的修正，避免弹窗贴边时反复跳动
      const currentLeft = modal.style.left ? Number.parseFloat(modal.style.left) || 0 : startLeft;
      const currentTop = modal.style.top ? Number.parseFloat(modal.style.top) || 0 : startTop;
      const leftCorrection = currentLeft - baseLeft;
      const topCorrection = currentTop - baseTop;
      const nextLeft = startLeft + leftOffset + leftCorrection;
      const nextTop = startTop + topOffset + topCorrection;
      baseLeft = startLeft + leftOffset;
      baseTop = startTop + topOffset;
      applyOffset('left', nextLeft, initialLeft);
      applyOffset('top', nextTop, initialTop);

      // 不能写内联 width/height：antd 的 Panel 每次渲染都会用 props 里的 width/height 重写内联样式，
      // 关闭/重渲染时会「闪回」原始尺寸。改为写 CSS 变量 + 标记属性，由样式表以 !important 接管
      modal.style.setProperty('--jeesite-modal-width', `${width}px`);
      modal.style.setProperty('--jeesite-modal-height', `${height}px`);
      modal.dataset.resized = 'true';
      modal.style.maxWidth = 'none';
      if (body) {
        body.style.height = `${Math.max(MIN_BODY_HEIGHT, height - fixedHeight)}px`;
        // ModalWrapper 默认用 maxHeight 限制内容高度，这里改为撑满
        const spinEl = body.querySelector('.spinDiv') as HTMLElement | null;
        if (spinEl) {
          spinEl.style.maxHeight = 'none';
          spinEl.style.height = '100%';
        }
      }
      keepInView(modal, wrap);
    };

    /**
     * 尺寸变化后修正位置：居中布局下放大会向上下左右同时扩展，
     * 弹窗靠上/靠边时标题栏会被推出可视区（关不掉、也拖不动），这里把整窗推回可视范围内
     */
    function keepInView(el: HTMLElement, wrapEl: HTMLElement | null) {
      if (!wrapEl) {
        return;
      }
      // 容器被滚动过（拖拽/缩放产生）时先归零，再基于可视矩形计算，避免坐标错乱
      wrapEl.scrollTop = 0;
      wrapEl.scrollLeft = 0;
      const wr = wrapEl.getBoundingClientRect();
      const r = el.getBoundingClientRect();
      const minLeft = wr.left + VIEWPORT_GAP;
      const minTop = wr.top + VIEWPORT_GAP;
      let dx = 0;
      let dy = 0;
      if (r.left < minLeft) {
        dx = minLeft - r.left;
      } else if (r.right > wr.right - VIEWPORT_GAP) {
        // 往左推，但推的上限是「左边最多贴到留白处」，避免把左边推出可视区
        dx = Math.max(wr.right - VIEWPORT_GAP - r.right, minLeft - r.left);
      }
      if (r.top < minTop) {
        dy = minTop - r.top;
      } else if (r.bottom > wr.bottom - VIEWPORT_GAP) {
        dy = Math.max(wr.bottom - VIEWPORT_GAP - r.bottom, minTop - r.top);
      }
      if (dx) {
        el.style.left = `${(Number.parseFloat(el.style.left) || 0) + dx}px`;
      }
      if (dy) {
        el.style.top = `${(Number.parseFloat(el.style.top) || 0) + dy}px`;
      }
    }

    const handlePointerUp = () => {
      window.removeEventListener('pointermove', handlePointerMove);
      window.removeEventListener('pointerup', handlePointerUp);
      window.removeEventListener('pointercancel', handlePointerUp);
      cleanupDrag = null;
    };

    cleanupDrag = handlePointerUp;
    window.addEventListener('pointermove', handlePointerMove);
    window.addEventListener('pointerup', handlePointerUp);
    window.addEventListener('pointercancel', handlePointerUp);
  }

  // 同 useModalDragMove：useTimeoutFn 必须在 setup 同步阶段调用
  const { start } = useTimeoutFn(() => {
    if (unref(context.open) && unref(context.resizable)) {
      bind();
    }
  }, 60);

  watchEffect(() => {
    if (unref(context.open) && unref(context.resizable)) {
      start();
    } else {
      clearRetry();
      unbind();
    }
  });

  onBeforeUnmount(() => {
    clearRetry();
    unbind();
  });

  return { bind };
}
