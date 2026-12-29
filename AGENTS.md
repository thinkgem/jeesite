---
description: 仅适用于 JeeSite Vue 前端工作区的 AI 经验规则：页面结构、API、表格表单、样式、允许与禁止、反复踩坑点
alwaysApply: true
enabled: true
---

# 0、总则

- **适用范围**：仅用于前端项目 `jeesite-vue`；改动后端 `jeesite` 工程时忽略本文件。
- **先看模板再写**：任何页面/表单/导入，先对照 `packages/core/views/sys/` 下既有实现，禁止自创结构。
  - 左树右表：`sys/empUser/index.vue`；列表：`sys/empUser/list.vue`；树表：`sys/office/list.vue`
  - 表单/校验/子表：`sys/empUser/form.vue`；树表表单：`sys/office/form.vue`；导入：`sys/empUser/formImport.vue`
- **先查 api 后写请求**：`packages/core/api/sys/*.ts` 已有就复用，不重复定义、不在 `.vue` 里直接写 `axios`。
- **组件使用**：优先使用 `packages/core/components` 公共组件，如：`BasicTable`、`BasicFrom`、`BasicTree`、`BasicDrawer`、`BasicModal` 等，如果有的组件就不要使用 antd 的原生组件。
- **最小改动**：不重排 import、不整体格式化、不改公共组件（`packages/core/components`、`packages/core/utils`）除非明确要求。
- **回答语言**：中文；注释、日志、提示文案一律中文。
- **目录边界**：只读写工作区内文件；其它目录需说明读取目的并获得允许。
- 中文回复；文案走 `t('中文')`；不加新依赖（改 `package.json` 需先确认）。
- 涉及 CodeGraph 索引项目时优先 `codegraph explore` 定位代码，再读文件。
- 涉及 JeeSite 概念、知识库、代码生成、ERM 时 **先 use jeesite skills**。
- 交付说明固定四段：读了哪些文件 / 为什么这么改 / 影响范围 / 如何验证。
- 禁止未经允许执行 `mvn`、`git commit`、`git push` 等命令。

# 1、页面结构（四件套）

- 目录 `views/<模块>/`：
  - `index.vue`：仅布局与左树（`PageWrapper` + `BasicTree` + `<ListView v-model:treeCodes>`），无业务逻辑。
  - `list.vue`：表格 + 抽屉宿主，`import InputForm from './form.vue'`，`<InputForm @register="registerDrawer" @success="handleSuccess" />`。
  - `form.vue`：新增/编辑抽屉，`useDrawerInner()`。
  - `formImport.vue`：导入弹窗，`useModalInner()`。
  - 子表单：`formXxx.vue`（如 `formUserRoleList.vue`）。
- `<script lang="ts" setup name="ViewsSysEmpUserList">`：用 `name` 属性，命名规则 `Views` + 路径驼峰 + `Index|List|Form|FormImport`。
- 组件命名大小写：`ref` 为主，子组件实例用 `shallowRef<InstanceType<typeof X>>()`，派生值用 `computed`。
- 导入：跨包用 `@jeesite/core/...` 别名；同目录子组件用相对 `./form.vue`；组件/`ref`/`computed` 显式 import（仅 `Input`、`a-button` 全局注册）。
- `defineProps` 用对象 + 全局 `PropType`（不 import）；`defineEmits` 用数组；`v-model` 回传用 `update:xxx`。

# 2、API 层

- 文件：`packages/core/api/<模块>/<实体>.ts`，首行 `const { ctxPath, adminPath } = useGlobSetting();`。
- 写法固定：
  - 列表/分页：`defHttp.post<Page<Xxx>>({ url: adminPath + '/模块/xxx/listData', params })`
  - 详情/树：`defHttp.get<Xxx>({ url: adminPath + '/模块/xxx/form', params })`
  - 保存：`defHttp.postJson<Xxx>({ url: adminPath + '/模块/xxx/save', params, data })`
  - 导入：`defHttp.uploadFile<UploadApiResult>({ url: ctxPath + adminPath + '/模块/xxx/importData', onUploadProgress }, params)`
  - 静默失败：`{ errorMessageMode: 'none' }`（仅在需要自行处理的场景）
- **URL 禁止硬编码前缀**（如 `/admin`、`/js/a`），必须走 `adminPath` / `ctxPath`。
- 分页字段固定 `pageNo` / `pageSize`（不是 `current`/`page`）。
- 类型定义在 api 文件内：`export interface Xxx extends TreeModel<Xxx> { field?: string; // 中文注释 }`，与后端实体属性名严格一致。

# 3、表格 / 表单

- 表格：统一用 `const [BasicTable, { reload, getForm }] = useBasicTable<Xxx>({...})`，模板直接使用 `<BasicTable>`，不再使用 `useTable` + `@register="registerTable"`。
- 列定义：`BasicColumn<Xxx>[]`，`key: 'a.fieldName'`（后端 SQL 别名），需要排序加 `sorter: true`，字典列写 `dictType`（自动渲染 DictLabel），操作列用 `actionColumn` + `auth: '模块:实体:动作'`。
- 表单：`const [BasicForm, { resetFields, setFieldsValue, updateSchema, validate }] = useBasicForm<Xxx>({ schemas, baseColProps: { md:24, lg:12 }, labelWidth: 120 })`。
- schame 字段：`field` 用后端属性路径（`employee.office.officeCode`），字典用 `component: 'Select'` + `componentProps: { dictType: 'sys_user_status', allowClear: true }`（无需 DictSelect），只读展示 `component: 'Text'`，动态显隐 `ifShow: () =>`，插槽 `slot: 'xxx'` + `show: () =>`。
- 校验：`rules: [{ required: true, message: t('不能为空') }]`，不用 Element/antd 手工 `ref.validate` 之外的自制校验器。

# 3.1 子表（表单内嵌表格 formXxxList.vue）

参照：`sys/empUser/formEmployeeOfficeList.vue`（可编辑行）、`sys/empUser/formUserRoleList.vue`（勾选型）。

## 命名与位置

- 子表组件与父表单同目录，命名 `formXxxList.vue`；父表单 `import FormXxxList from './formXxxList.vue'`。

## 父表单三处接线（缺一不可）

1. schemas 占位（`slot` + `show` 必须有，`field` 用后端实体属性路径）：
   `{ label: t('附属机构'), field: 'employee.employeeOfficeList', component: 'Input', colProps: { md: 24, lg: 24 }, slot: 'employeeOfficeList', show: () => op.value === 'add' || op.value === 'edit' }`
2. template（插槽名 = `schema.slot`）：
   `<BasicForm><template #employeeOfficeList><FormXxxList ref="formXxxListRef" /></template></BasicForm>`
3. 引用与生命周期：
   - `const formXxxListRef = shallowRef<InstanceType<typeof FormXxxList>>();`
   - `useDrawerInner` 回调开头：`await resetFields(); formXxxListRef.value?.clearTableData();`，数据加载后 `formXxxListRef.value?.setTableData(record.value, ...)`
   - `handleSubmit` 里 `const data = await validate();` **之后**再 `await formXxxListRef.value?.getTableData(data)` / `getSelectRowKeyString(data)`，然后一次性提交父对象

## 子表必须 expose 三个方法

`defineExpose({ getTableData | getSelectRowKeyString, setTableData, clearTableData })`

### A. 可编辑行子表（增删改）

- 表格配置：`useBasicTable({ actionColumn: { width: 60, actions: (r) => [{ icon: 'i-ant-design:delete-outlined', color: 'error', popConfirm: { title: t('是否确认删除'), confirm: handleRowDelete.bind(this, r) }, auth: '模块:实体:edit' }] }, rowKey: 'id', pagination: false, bordered: true, size: 'small', inset: true })`
- 新增行：`tableAction.insertTableDataRecord({ id: 'rid_' + new Date().getTime(), isNewRecord: true, editable: true })`（临时 id 必须 `rid_` 前缀）
- 删除行：`tableAction.deleteTableDataRecord(record)`
- 行内编辑列：`{ title, dataIndex, dataLabel, width, align, editRow: true, editComponent: 'TreeSelect' | 'Select' | 'Input', editComponentProps, editRule: true }`；`dataLabel` 用于名称回显，`editComponentProps.api` 传树接口（如 `officeTreeData`）
- 点击行进入编辑：`@row-click` → `data.onEdit?.(true, false)`
- 新增按钮：`<a-button class="mt-2" @click="handleRowAdd" v-auth="'模块:实体:edit'"><Icon icon="i-ant-design:plus-circle-outlined" /> {{ t('新增') }}</a-button>`
- `getTableData(data)`：逐行 `await record.onEdit?.(false, true)` 校验，任一失败则
  `throw { errorFields: [{ name: ['employeeOfficeList'] }], message: t('附属机构填写有误，请根据提示修正') }`；
  成功后写回父对象 `data.employee.employeeOfficeList = tableList` 并 return
- `setTableData(data, ...)`：先 `tableAction.setColumns([...])` 再 `tableAction.setTableData(data.employee?.employeeOfficeList || [])`
- `clearTableData()`：`setTableData([])`（行编辑态一并清空）

### B. 勾选型子表（多对多关联）

- 配置：`useBasicTable({ columns, rowSelection: { type: 'checkbox' }, pagination: false, bordered: true, size: 'small', inset: true })`
- `getSelectRowKeyString(data)`：`data.userRoleString = tableAction.getSelectRowKeys().join(','); return data.userRoleString;`
  （后端接收逗号分隔字符串，不传对象数组）
- `setTableData(data, ctrlPermi)`：`await xxxTreeData({...})` → `tableAction.setTableData(dataSource || [])` → `tableAction.setSelectedRowKeys(data.roleList?.map((i) => i.id) || [])`
- `clearTableData()`：`setTableData([])` + `setSelectedRowKeys([])`

## 禁止

- 禁止在父表单里内联手写子表列与增删逻辑，必须抽成独立 `formXxxList.vue`。
- 禁止子表自己调用 `xxxSave` 提交；子表只收集/校验数据，由父表单一次性提交。
- 禁止用 `v-model` 手工双向绑定子表数组，统一走 expose 方法。
- 禁止子表 `showMessage` 后继续提交；校验失败必须 `throw` 带 `errorFields` 的对象，由父表单 `catch` 统一提示。
- 禁止省略 `rowKey` / `pagination: false` / `inset`，否则行编辑状态错乱、与既有页面样式不一致。

# 4、交互与样式

- 消息统一 `const { showMessage, createConfirm, showMessageModal } = useMessage();`，成功用 `showMessage(res.message)`；确认用操作列 `popConfirm` 或 `<Popconfirm>`；需要输入内容用 `createConfirm({ content: [h(...)], onOk })`。
- 提交固定模板：
  `try { const data = await validate(); setDrawerProps({ confirmLoading: true }); await xxxSave(data); showMessage(...); closeDrawer(); } catch (e:any) { if (e?.errorFields) showMessage(e.message || t('common.validateError')); } finally { setDrawerProps({ confirmLoading: false }); }`
- HTTP 默认 `errorMessageMode: 'modal'`，业务失败会自动弹窗，页面不用判断 `res.result`；只有 `errorMessageMode:'none'` 时才需自行处理。
- 样式：**UnoCSS 原子类**（`m-1 pr-1 ml-4 text-left cursor-pointer`），views 下原则上不写 `<style>`；确需写用 `<style lang="less">` + 自有 class 前缀（禁止 scss）。
- 图标：`<Icon icon="i-ant-design:download-outlined" />`，集合限 `i-ant-design:` / `i-fluent:` / `i-clarity:` / `i-fa:` / `i-bi:`。
- 权限：模板 `v-auth="'模块:实体:edit'"`，操作列 `auth`，抽屉确认按钮 `:okAuth="..."`；权限串必须与后端 `@RequiresPermissions` 一致。

# 5、反复踩坑点（每次检查）

1. `beforeFetch` 必须 `return params`，漏 return 会导致查询条件丢失。
2. 树表必须 `isTreeTable: true` + `pagination: false`，展开在 `fetchSuccess` 里 `nextTick(expandAll)`。
3. 分页写成 `pageNo/pageSize`，写 `current` 无效。
4. 保存时必须带 `isNewRecord`；关抽屉用 `setTimeout(closeDrawer)`，否则 message 被遮挡。
5. 父子弹窗必须 `useDrawer()`/`useModal()` 打开、子 `useDrawerInner()`/`useModalInner()` 接收，不要用 `visible` 手写。
6. 抽屉宽度固定 `width="70%"`，弹窗 `:minHeight="120" :width="400"`。
7. 左树联动：`watch(() => props.treeCodes)` → `getForm().setFieldsValue({...})` → `reload()`；重置时 `emit('update:treeCodes', [])`。
8. 字段名五处一致：后端实体属性、`@Column attrName`、api `interface`、`columns.key`（`a.xxx`）、`schemas.field`。
9. 字典不手写 `label` 映射，用 `dictType`；状态不写魔法值。
10. 不要新增全局组件/指令、不要改 `settings/componentSetting.ts` 的分页字段、不要引入新 UI 库。
11. 子表：`useDrawerInner` 回调开头必须 `clearTableData()`，否则再次打开残留上次数据；`handleSubmit` 里子表 `getTableData` 必须在 `validate()` 之后调用，否则父字段未通过校验却先写入了子表数据。
12. 子表 `field` 必须是后端实体的完整路径（`employee.employeeOfficeList`），且 `getTableData` 写回同一路径，否则保存后子表数据丢失。

# 6、自检清单

- 页面四件套齐全（index/list/form/formImport），组件名与 `name` 一致。
- api 复用且路径拼接使用 `adminPath`，参数类型与后端一致。
- 权限指令、按钮 `okAuth`、操作列 `auth` 三处与后端权限串一致。
- 无裸中文提示（除 `helpMessage` 等边角），无手写样式，无新增依赖。
- 子表：三处接线（schema slot / template 插槽 / ref 生命周期）齐全，expose 三方法齐全，校验失败抛 `errorFields`。
- 与模板页面 diff 检查：结构、命名、提交模板、错误处理是否一致。
