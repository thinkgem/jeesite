/**
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 * @author ThinkGem
 */
import type { BasicColumn } from '@jeesite/core/components/Table';
import type { FormSchema } from '@jeesite/core/components/Form';

/**
 * 字段权限类型：view 查看权限、edit 编辑权限
 */
export type FieldScopeType = 'edit' | 'view';

/**
 * 字段权限配置
 * 后端 Model 中 model.addAttribute("fieldScope", sqlMap().getFieldScope().getFilterConfig())
 * 返回的结构为：{ viewExclude: [], viewInclude: [], editExclude: [], editInclude: [] }
 */
export interface FieldScopeConfig {
  viewExclude?: string[];
  viewInclude?: string[];
  editExclude?: string[];
  editInclude?: string[];
}

/**
 * 默认包含的属性名（通用字段）
 * 对应后端配置：role.fieldScope.defaultIncludeAttrNames
 * 与后端 MapperHelper.defaultIncludeAttrNames 保持一致
 */
export const DEFAULT_INCLUDE_ATTR_NAMES = [
  'createBy',
  'createDate',
  'updateBy',
  'updateDate',
  'status',
  'corpCode',
  'corpName',
];

export interface UseFieldScopeOptions {
  /**
   * 默认包含的属性名，一般无需设置
   */
  defaultIncludeAttrNames?: string[];
}

/**
 * 字段权限控制
 * 按后端下发的字段权限配置，控制表格列显示、表单字段显示与编辑
 *
 * @example
 * const { filterColumns, filterSchemas } = useFieldScope();
 * const res = await empUserList();
 * const columns = filterColumns(tableColumns, res.fieldScope); // 查看权限：过滤表格列
 * const schemas = filterSchemas(inputFormSchemas, res.fieldScope); // 编辑权限：过滤表单字段
 */
export function useFieldScope(options: UseFieldScopeOptions = {}) {
  const defaultIncludeAttrNames = options.defaultIncludeAttrNames || DEFAULT_INCLUDE_ATTR_NAMES;

  /**
   * 获取指定类型的排除、包含属性集合
   * @param type 字段权限类型
   * @param suffix 集合后缀（Exclude、Include）
   * @param fieldScopeConfig 字段权限配置，不传时使用 useFieldScope 传入的配置
   */
  function getAttrNames(
    type: FieldScopeType,
    suffix: 'Exclude' | 'Include',
    fieldScopeConfig?: FieldScopeConfig | null,
  ): string[] | undefined {
    const attrNames = (fieldScopeConfig || {})[`${type}${suffix}`];
    return attrNames && attrNames.length > 0 ? attrNames : undefined;
  }

  /**
   * 是否排除该属性（与后端 MapperHelper.isExcludeAttrNames 逻辑一致）
   * 1、排除全部（*）、或属性在排除列表中，则排除；
   * 2、定义了包含列表，且属性不在包含列表中（通用字段除外），则排除。
   * @param attrName 实体属性名
   * @param excludeAttrNames 排除的属性集合
   * @param includeAttrNames 包含的属性集合
   */
  function isExcludeAttrNames(attrName: string, excludeAttrNames?: string[], includeAttrNames?: string[]): boolean {
    if (excludeAttrNames?.includes('*')) {
      return true;
    }
    if (excludeAttrNames?.includes(attrName)) {
      return true;
    }
    if (includeAttrNames && !includeAttrNames.includes(attrName) && !defaultIncludeAttrNames.includes(attrName)) {
      return true;
    }
    return false;
  }

  /**
   * 是否有字段权限
   * @param attrName 实体属性名（如 userName、employee.office.officeCode）
   * @param type 字段权限类型，默认查看权限（view、edit）
   * @param fieldScopeConfig 字段权限配置，不传时使用 useFieldScope 传入的配置
   */
  function hasField(
    attrName?: string,
    type: FieldScopeType = 'view',
    fieldScopeConfig?: FieldScopeConfig | null,
  ): boolean {
    if (!attrName) {
      return false;
    }
    return !isExcludeAttrNames(
      attrName,
      getAttrNames(type, 'Exclude', fieldScopeConfig),
      getAttrNames(type, 'Include', fieldScopeConfig),
    );
  }

  /**
   * 获取表格列对应的实体属性名
   * 优先取 dataIndex（实体属性路径），没有时取 key（后端 SQL 别名）转换后的属性名
   * @param column 表格列
   */
  function getColumnAttrName(column: BasicColumn): string {
    const dataIndex = column.dataIndex as string | number | readonly (string | number)[] | undefined;
    if (Array.isArray(dataIndex)) {
      return dataIndex.filter((item) => typeof item === 'string').join('.');
    }
    if (typeof dataIndex === 'string') {
      return dataIndex;
    }
    if (typeof column.key === 'string') {
      // SQL 别名转属性名，如 a.user_name => userName
      return column.key.replace(/^[a-z]\w*\./i, '').replace(/_(\w)/g, (_, char: string) => char.toUpperCase());
    }
    return '';
  }

  /**
   * 过滤表格列（字段查看权限）
   * 分组列会递归过滤，子列全部被排除时整组隐藏；无属性名的列（序号、操作等）不参与控制
   * @param columns 表格列
   * @param fieldScopeConfig 后端下发的字段权限配置（即 res.fieldScope）
   * @param type 字段权限类型，默认查看权限（view、edit）
   */
  function filterColumns<T = Recordable>(
    columns: BasicColumn<T>[],
    fieldScopeConfig?: FieldScopeConfig | null,
    type: FieldScopeType = 'view',
  ): BasicColumn<T>[] {
    const result: BasicColumn<T>[] = [];
    for (const column of columns) {
      // 分组列：递归过滤子列，子列全部被排除时整组隐藏
      if (column.children && column.children.length > 0) {
        const children = filterColumns(column.children, fieldScopeConfig, type);
        if (children.length > 0) {
          result.push({ ...column, children } as BasicColumn<T>);
        }
        continue;
      }
      const attrName = getColumnAttrName(column as BasicColumn);
      // 无属性名的列（序号、操作、按钮等）不参与字段权限控制
      if (!attrName || hasField(attrName, type, fieldScopeConfig)) {
        result.push(column);
      }
    }
    return result;
  }

  /**
   * 过滤表单字段（字段查看、编辑权限）
   * 分组标题、分割线等布局字段，以及子表、关联数据等插槽字段不参与控制
   * @param schemas 表单配置
   * @param fieldScopeConfig 后端下发的字段权限配置（即 res.fieldScope）
   * @param type 字段权限类型，默认编辑权限（view、edit）
   */
  function filterSchemas<T = Recordable>(
    schemas: FormSchema<T>[],
    fieldScopeConfig?: FieldScopeConfig | null,
    type: FieldScopeType = 'edit',
  ): FormSchema<T>[] {
    const layoutComponents = ['FormGroup', 'Divider'];
    return schemas.filter((schema) => {
      const component = schema.component as unknown as string;
      if (layoutComponents.includes(component)) {
        return true;
      }
      // 插槽字段（子表、关联数据、扩展表单等）由各自的接口控制，不参与字段权限控制
      if (schema.slot) {
        return true;
      }
      const attrName = schema.field as unknown as string;
      return !attrName || hasField(attrName, type, fieldScopeConfig);
    });
  }

  return {
    hasField,
    filterColumns,
    filterSchemas,
  };
}
