import type { Menu as MenuType } from '@jeesite/core/router/types';
import type { MenuState } from './types';

import { computed, Ref, toRaw, watch } from 'vue';

import { unref } from 'vue';
import { uniq } from 'lodash-es';
import { getAllParentPath } from '@jeesite/core/router/helper/menuHelper';

import { useTimeoutFn } from '@jeesite/core/hooks/core/useTimeout';
import { useDebounceFn } from '@vueuse/core';

export function useOpenKeys(
  menuState: MenuState,
  menus: Ref<MenuType[]>,
  accordion: Ref<boolean>,
  mixSider: Ref<boolean>,
  collapse: Ref<boolean>,
) {
  const debounceSetOpenKeys = useDebounceFn(setOpenKeys, 50);
  let lastPath = '';
  async function setOpenKeys(path: string) {
    lastPath = path;
    const native = true; //!mixSider.value;
    useTimeoutFn(
      () => {
        const menuList = toRaw(menus.value);
        // console.log('SidebarMenu.menuList', menuList);
        if (menuList?.length === 0) {
          menuState.activeSubMenuNames = [];
          menuState.openNames = [];
          return;
        }
        let keys: string[] = getAllParentPath(menuList, path);
        // console.log('SidebarMenu.getAllParentPath', path, keys, menuList);
        // if (keys.length === 0) {
        //   const currentPaths = sessionStorage.getItem('temp-sidebar-paths');
        //   if (currentPaths) {
        //     keys = currentPaths.split(',');
        //   }
        // } else {
        //   sessionStorage.setItem('temp-sidebar-paths', keys.join(','));
        // }
        if (keys.length === 0) {
          return;
        }

        if (!unref(collapse)) {
          if (!unref(accordion)) {
            menuState.openNames = uniq([...menuState.openNames, ...keys]);
          } else {
            menuState.openNames = keys;
          }
        }
        // 折叠态 openNames 恒为空，需用当前路由的父级链标记激活父级菜单
        menuState.activeSubMenuNames = unref(collapse) ? keys : menuState.openNames;
        // console.log('SidebarMenu.setOpenKeys', path, menuState.openNames);
      },
      30,
      native,
    );
  }

  // 页面刷新时菜单数据异步加载，加载完成后按最近路由重算激活父级
  watch(
    menus,
    (list) => {
      if (list?.length && lastPath) {
        debounceSetOpenKeys(lastPath);
      }
    },
    { flush: 'post' },
  );

  const getOpenKeys = computed(() => {
    return menuState.openNames;
  });

  return { setOpenKeys: debounceSetOpenKeys, getOpenKeys };
}
