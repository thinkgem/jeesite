---
description: 仅适用于 JeeSite 后端工作区的 AI 经验规则：编程习惯、日志习惯、开发流程、允许与禁止、反复踩坑点
alwaysApply: true
enabled: true
---

# 0、总则（先做什么，不做什么）

- **适用范围**：仅用于后端项目 `jeesite`；改动前端 `jeesite-vue` 工程时忽略本文件。
- **先搜后写**：动手前必须确认类 / 方法 / SQL / 前端 api 是否已存在（`search_content`、`codegraph_explore`）。禁止凭印象编造 JeeSite 的类名、方法名、注解、配置项。
- **能复用就不新建**：优先复用现有 Service / 工具类 / 组件 / 页面；不新增重复工具类、不新增无必要 DTO、不新增依赖（改 `pom.xml` 必须先说明并取得同意）。
- **最小改动**：只改与需求相关的文件，禁止整文件重写、禁止顺手重构、禁止改格式（Tab/换行）。
- **回答语言**：中文；注释、日志、提示文案一律中文。
- **目录边界**：只读写工作区内文件；其它目录需说明读取目的并获得允许。
- 中文回复；文案走 `text("中文")`；不加新依赖（改 `pom.xml` 需先确认）。
- 涉及 CodeGraph 索引项目时优先 `codegraph explore` 定位代码，再读文件。
- 涉及 JeeSite 概念、知识库、代码生成、ERM 时 **先 use jeesite skills**。
- 交付说明固定四段：读了哪些文件 / 改了哪些文件 / 为什么这么改 / 影响范围 / 如何验证。
- 禁止未经允许执行 `mvn`、`git commit`、`git push` 等命令。

# 1、允许 / 禁止（强制）

| 场景 | 允许（本项目既有习惯） | 禁止 |
|---|---|---|
| 简化代码 | 手写 getter/setter、显式 import | Lombok（`@Data`、`@Slf4j`、`@Builder` 全库无使用） |
| ORM | JeeSite 自有 `@Table`/`@Column` + `sqlMap` + XML | MyBatis-Plus（`@TableName`、`BaseMapper`、`LambdaQueryWrapper`，项目无此依赖） |
| 依赖注入 | 构造器注入 + `protected final` | `@Autowired` 字段注入 |
| 事务 | 写方法上加 `@Transactional` | 类级 `@Transactional`、`@Transactional(readOnly = true)`（全库 0 处） |
| 字符串工具 | `com.jeesite.common.lang.StringUtils`（`isBlank`/`isNotBlank`） | `org.apache.commons.lang3.StringUtils` |
| 集合创建 | `ListUtils.newArrayList()`、`MapUtils.newHashMap()` | `new ArrayList<>()`、`new HashMap<>()` |
| JSON 处理 | `com.jeesite.common.mapper.JsonMapper`（`toJson`、`fromJson`、`fromJsonForMapList`、`validate`） | fastjson / fastjson2（`JSON`、`JSONObject`、`JSONArray`）、Gson、手写 `new ObjectMapper()`、`JSON.toJSONString`，以及任何其它第三方 JSON 工具（项目无此依赖） |
| 权限 | `@RequiresPermissions("模块:实体:view")` | `@PreAuthorize` / `hasPermi` |
| 操作日志 | 由 `LogInterceptor` → `LogUtils.saveLog` 统一记录 | 手写 `@Log(title=..., businessType=...)` |
| 后台 Controller | `@Controller` + `extends BaseController` + `${adminPath}` | 随意自造 URL 前缀 |
| 接口参数 | `@Validated @ModelAttribute("xxx") Xxx entity`（框架层已实现：参数带 `@Validated` 时无需再加 `@RequestBody`，同一方法同时支持表单参数与 JSON 请求体两种提交） | 后台页面用 `@RequestBody` 传实体 |
| 接口返回 | 页面返回视图名（Vue 与 Beetl 共用一个 URL 时同样只返回视图名，框架层解析不到视图会自动把 Model 序列化为 JSON 返回）；纯数据接口用 `@ResponseBody` + `renderResult(Global.TRUE, text("..."))` | 自造 `ResponseData` 包装类；用 `ServletUtils.isAjaxRequest` 手写 JSON 分支 |
| 异常 | `throw new ServiceException(text("中文提示"))` | `throw new RuntimeException` 顶业务异常、空 catch 吞异常 |
| 日志对象 | 字段名 `logger`，`protected static final Logger logger = LoggerFactory.getLogger(Xxx.class)` | 字段名 `log`（新代码）、`System.out.println` |
| 字典 | `DictUtils.getDictList` / `getDictLabel` | 手写 if-else 翻译字典 |
| 状态 | `STATUS_NORMAL / STATUS_DISABLE / STATUS_DELETE` 等常量 | 魔法值 `"0"`/`"1"` 散落业务代码 |
| 国际化 | `text("中文")`、`Global.getText("中文")` | 裸写英文 key、拼字符串提示 |
| 配置读取 | 常量/部署期配置用 `Global.getProperty("键", "默认值")`（强类型用 `getPropertyToXxx`）；需客户运行期修改的配置才用 `Global.getConfig` / `getConfigToXxx` | `@Value` 注入再手工 `parse`、`try-catch` 兜底、自写配置解析方法/工具类（如 `getXxxConfig`、`getPageSizeConfig`） |
| 方法入参 | 优先传实体对象（现有 entity） | 一长串 `String`/`Integer` 基本类型参数（无实体时才退化为基本类型，且不超过 3 个） |
| 缩进 | **Tab** | 空格缩进、整文件格式化（会产生大量无意义 diff） |

# 2、日志习惯

- 声明：`protected static final Logger logger = LoggerFactory.getLogger(XxxService.class);`；Controller/Service 继承 `BaseController`/`BaseService` 时可直接用父类 `logger`，不必重复声明。
- 占位符：一律 `{}`，禁止 `+` 拼接；异常必须作为最后一个参数：
  - `logger.error("保存对话消息失败：{}", e.getMessage(), e);`
  - `logger.error("Download image error: {}, url: {}", res.statusCode(), image.getUrl());`
- 级别语义：
  - `error`：业务/系统失败，需要人工关注（外部接口失败、数据写入失败）。
  - `warn`：可恢复、已降级（如 MCP 服务加载失败、远程调用重试成功）。
  - `debug`：可忽略的细节（解析失败、缓存未命中、事务测试信息），不加 `isDebugEnabled()` 判断。
  - `info`：仅关键业务节点（启动、任务开始/结束），禁止在循环体内 `info`。
- 禁止打印：密码/密钥/Token、身份证/银行卡、手机号全量、完整 SQL 与结果集、大对象 `toString()`、循环内逐条日志。
- `catch` 禁止空实现：至少 `logger.debug("xxx失败：{}", e.getMessage())` 或转 `ServiceException`。
- 日志文案：业务模块用中文，通用/底层组件可用英文，同一文件内保持一致。

# 3、编程习惯（后端）

## 3.1 Entity

- 注解：`@Table(name="表名", alias="a", label="中文名", columns={@Column(name="字段", attrName="属性", label="中文", queryType=QueryType.LIKE)}, joinTable={...}, orderBy="a.update_date DESC")`。
- 继承 `DataEntity<T>`（树结构 `TreeEntity<T>`），`@Serial private static final long serialVersionUID = 1L;`。
- 字段 `protected` + 中文行尾注释 + 手写 getter/setter。
- 校验注解写在 **getter** 上并带中文 message：`@NotBlank(message="...不能为空")`、`@Size(min=0,max=200,message="...长度不能超过 200 个字符")`。
- 日期：`@JsonFormat(pattern="yyyy-MM-dd")` / `"yyyy-MM-dd HH:mm"`。
- Excel：`@ExcelFields({@ExcelField(title="...", attrName="...", align=Align.LEFT, sort=20, dictType="...")})`。
- 区间查询：约定方法名 `getXxx_gte()`/`getXxx_lte()`，内部 `sqlMap.getWhere().and("字段", QueryType.GTE, v)`。

## 3.2 Dao / Mapper

- `@MyBatisDao public interface XxxDao extends CrudDao<Xxx> { }`（树 `TreeDao`）。
- XML 放 `src/main/resources/mappings/modules/<模块>/XxxDao.xml`，namespace 为 Dao 全名，SQL 主体使用 `${sqlMap.column.toSql()}` / `table` / `where` / `order`，条件通过实体 `queryType` 驱动，禁止在 XML 里堆 if 拼接。
- 不写 MyBatis 注解 SQL（`@Select`）。

## 3.3 Service

- `@Service` + `extends CrudService<XxxDao, Xxx>`（树 `TreeService`），构造器注入 Dao。
- 方法命名固定：`get`、`findList`、`findPage`、`findSubList`、`save`、`updateStatus`、`delete`、`importData`；重写父类方法必须 `@Override`。
- 新增/修改前调用 `entity.preInsert()` / `entity.preUpdate()`，主键由框架生成（需手工编号才用 `IdGen.randomBase62(n)`）。
- 附件保存：`FileUploadUtils.saveFileUpload(entity, entity.getId(), "xxx_file")`。
- 数据权限：重写 `addDataScopeFilter`，用 `entity.sqlMap().getDataScope().addFilter(...)`。
- 大逻辑拆分到 `*.service.support.XxxServiceSupport`，不要写千行 Service。
- 禁止在 Service 里写权限判断（权限在 Controller），禁止 Service 依赖 Controller/HttpServletRequest。
- 列表查询（`findList`/`findPage`）禁止加载附表（一对一、多对多）或逐行查询子表，避免 N+1；列表需要展示关联字段时使用多对一（`MANY_TO_ONE`）JoinTable 联表。
- 多对一 `@JoinTable` 按需加载：注解统一用 `lazy = true`；只有确实需要联表字段的查询才在 Service 层调用 `findList`/`findPage` **之前**对查询实体显式执行 `entity.sqlMap().loadJoinTableAlias("别名")`（多个别名逗号分隔），不在实体查询方法或 Mapper XML 内部加载，避免无关查询都带上 JOIN。

## 3.4 Controller

- 类：`@Controller` + `extends BaseController` + `@RequestMapping(value="${adminPath}/模块/实体")`；类头 Javadoc 写中文名 + `@author` + `@version`。
- 权限：每个方法一个 `@RequiresPermissions("模块:实体:view|edit")`。
- 分页：`entity.setPage(new Page<>(request, response)); return service.findPage(entity);`
- 兜底加载：`@ModelAttribute("xxx") public Xxx get(String id, boolean isNewRecord)`。
- 校验：`@Validated @ModelAttribute("xxx") Xxx entity`，配合 `BindingResult` 返回 `renderResult(Global.FALSE, ...)`。
- 参数绑定：参数带 `@Validated` 时，框架层已同时支持表单参数（`application/x-www-form-urlencoded`）与 JSON 请求体两种提交，**不要再加 `@RequestBody`**，也不要为 JSON 单独加 `consumes` 的重载方法；Vue 用 JSON 提交、Beetl 用表单提交时共用同一个方法即可。
- 导出/导入/树数据等固定方法名：`exportData`、`importData`、`treeData`、`listData`。
- 前后端共用一个入口时，不要自己判断 Ajax 返回 JSON：照常 `model.addAttribute(...)` 后 `return "模块/页面"`，框架层已实现「能解析到视图则渲染视图，解析不到视图则把 Model 数据序列化为 JSON 返回」，Vue 页面与 Beetl 页面共用同一个 URL（返回值里的 Model 属性名即 JSON 字段名，前后端要一致）。

## 3.5 模块与脚本

- 包结构：`com.jeesite.modules.<模块>.{entity,dao,service,web,utils,config,db}`。
- 建表脚本必须按库分别提供：`src/main/resources/db/create/{mysql,oracle,postgresql,mssql,h2}/<模块>.sql`。
- 变更脚本放 `src/main/resources/db/upgrade/`。
- 新增功能必须同步菜单/按钮权限数据（`sys_menu`，以及角色授权数据），否则页面不可见。
- 新建模块优先对照代码生成模板 `modules/core/src/main/resources/templates/modules/gen/crud/*.xml`，保持与生成器一致的写法。

## 3.6 注释与格式

- 文件头版权注释保留，不删不改；类头 `/** 中文名 */ @author @version(yyyy-MM-dd)`。
- 每个 `public` 方法写中文 Javadoc，`@param` / `@return` 齐全；关键分支写中文行内注释。
- 方法注释描述"做什么"，不写"改了哪行"这类过程性注释；禁止提交调试用注释与 `TODO`（确需保留时写 `// TODO: 原因 - 负责人`）。

## 3.7 配置读取（强制）

- **优先 `Global.getProperty`**：常量、部署期配置（改配置需重启）一律用 `Global.getProperty("键", "默认值")`，强类型用 `getPropertyToInteger` / `getPropertyToBoolean` / `getPropertyToLong` 等 `getPropertyToXxx` 系列，缺省值写在第二个参数，如 `Global.getPropertyToInteger("ai.chat.listPageSize", "100")`。
- **`Global.getConfig` 只给运行期配置用**：`Global.getConfig` / `getConfigToXxx` 会额外加载 `sys_config` 表（后台「参数配置」可改），只有确实需要客户在运行时修改的配置才用它；不要图省事把所有配置都写成 `getConfig`。
- `getPropertyToXxx` / `getConfigToXxx` 的具体方法名（`Integer`、`Boolean`、`Long`、`Array`）以 `com.jeesite.common.config.Global` 实际提供的方法为准，不凭印象编造。
- 禁止 `@Value("${...}")` 注入后再自行 `Integer.parseInt` / `Boolean.parseBoolean` 并 `try-catch` 兜底，也不允许为读配置新增私有方法或工具类（如 `getXxxConfig`、`getPageSizeConfig`、`getStreamIdleTimeout`）。
- 读取结果要直接赋给常量或直接使用；上下限校验（如每页条数不超过上限）属于业务判断，用简单判断处理，不要和配置读取揉进同一个自定义解析方法里。
- 常量在类加载时读取一次，修改配置需重启生效，注释里必须写清「配置键 + 默认值」，并说明它是 `getProperty`（属性文件）还是 `getConfig`（sys_config 运行期可改）。

## 3.8 取值与兜底（强制）

- 配置值、入参、已有对象的字段，按约定格式直接使用，**禁止再套一层清洗**：不要出现 `trim()`、`trimToEmpty()`、`removeEnd(x, "/")` 再去尾斜杠，也不要 `isNotBlank` 双分支里各写一遍同样的处理。
- 缺省值只在一个地方给：`Global.getProperty("键", "默认值")` 的第二个参数，或 `StringUtils.defaultIfBlank(值, 默认值)`；禁止 `if/else` 两分支重复赋值。
- 格式约定写在配置注释里（如「结尾不要带斜杠」「多个用逗号分隔」），由配置方遵守；确需兼容历史配置时才加一次兼容处理，并注明原因。

## 3.9 JSON 处理（强制）

- **唯一入口**：对象与 JSON 字符串互转一律用 `com.jeesite.common.mapper.JsonMapper`，禁止 fastjson / fastjson2（`JSON`、`JSONObject`、`JSONArray`、`JSON.toJSONString`、`JSON.parseObject`）、Gson、手写 `new ObjectMapper()`，也不允许为 JSON 处理新建工具类。
- 常用写法（以 `common/src/main/java/com/jeesite/common/mapper/JsonMapper.java` 实际方法为准）：
  - 序列化：`JsonMapper.toJson(object)`；按视图序列化：`JsonMapper.toJson(object, XxxJsonView.class)`。
  - 反序列化：`JsonMapper.fromJson(jsonString, Xxx.class)`；转列表：`JsonMapper.fromJsonForMapList(jsonString)`。
  - 校验字符串是否合法 JSON：`JsonMapper.validate(jsonString)`。
- 前端传来的 JSON 字符串、`sys_config` 里存的 JSON 配置、第三方接口返回的 JSON，统一走 `fromJson` / `fromJsonForMapList` 解析，禁止字符串截取、`split`、正则手工解析。
- 需要拼 JSON 返回时用 `JsonMapper.toJson(...)` 生成，禁止手写字符串拼接 `{"key":"value"}`（易漏转义，产生非法 JSON）。
- 日志、消息里打印 JSON 用序列化结果，禁止直接 `toString()` 大对象；`@JsonFormat` / `@JsonIgnore` / `@JsonView` 等 Jackson **注解**可以继续用在实体上，但序列化动作仍必须走 `JsonMapper`。

# 4、反复出错的点（每次都检查）

1. 误用 Lombok / MyBatis-Plus / `commons-lang3.StringUtils` → 编译或风格不符。
2. `@Transactional` 加到查询方法或类上；忘加在 `save`/`delete` 写方法上。
3. 日志写成 `logger.error("x" + e)` 或 `log.error(e.getMessage())`（丢掉堆栈、丢掉占位符）。
4. 添加了 `preInsert()`/`preUpdate()` 导致创建人/更新人/时间/主键，DAO 层会自动处理。
5. 忘记 `@RequiresPermissions` 或权限串拼错（模块:实体:动作）。
6. 忘记同步 SQL 脚本（建表 + 菜单初始化），换库后启动失败。
7. 用 `new ArrayList<>()`、`new HashMap<>()` 替代项目工具类。
8. 方法参数用一长串基本类型，而不是复用实体对象。
9. 擅自读取 `framework`、反编译类、外部路径来"猜"框架实现 → 应先询问用户。
10. 改前端/后端字段名不同步（实体属性、`@Column attrName`、XML 字段、Vue `key: 'a.xxx'`、api interface 四处必须一致）。
11. 配置读取自行解析（`@Value` + `Integer.parseInt` + `try-catch`、自写 `getXxxConfig` 方法/工具类）→ 改用 `Global.getPropertyToXxx`；只有需要客户运行期修改的配置才用 `Global.getConfigToXxx`。
12. 常量/部署期配置误用 `Global.getConfig`（走 `sys_config` 表，多一次表加载，且并非所有场景都需要运行期可改）→ 应改用 `Global.getProperty`。
13. 在 Controller 里用 `ServletUtils.isAjaxRequest` 判断后手写 JSON 返回（还有把 JSON 字符串当视图名返回的风险）→ 框架已支持视图解析不到时返回 Model 的 JSON，页面方法只需 `return "模块/页面"`。
14. 对配置值/入参做重复清洗（`trim()`、`trimToEmpty()`、`removeEnd` 去尾斜杠、`isNotBlank` 双分支各赋一遍值）→ 缺省值只给一次（`Global.getProperty(键, 默认值)` 或 `StringUtils.defaultIfBlank`），格式约定写在配置注释里。
15. JSON 处理引入 fastjson / fastjson2 / Gson / `new ObjectMapper()`，或手写字符串拼 JSON → 一律改用 `com.jeesite.common.mapper.JsonMapper`（`toJson`、`fromJson`、`fromJsonForMapList`、`validate`）。
16. 给带 `@Validated` 的接口参数再加 `@RequestBody`，或为 JSON 提交另写一个 `consumes = application/json` 的重载方法 → 框架层已支持「`@Validated` 时表单参数与 JSON 请求体同时绑定」，一个方法即可，多加反而导致表单提交（Beetl 页面）失效。
17. 在列表查询中按行加载附表（一对一）或子表造成 N+1 → 附表禁止在 `findList`/`findPage` 中加载；列表展示关联字段改用多对一（`MANY_TO_ONE`）join 联表。

# 5、验证清单（提交前自检）

- 编译层面：import 是否来自 `com.jeesite.*`；是否有未使用 import。
- 数据层面：SQL 脚本、菜单权限、字典类型是否齐全，多数据库是否覆盖。
- 配置层面：常量/部署期配置是否用 `Global.getPropertyToXxx`；只有运行期可改的才用 `Global.getConfigToXxx`；有无 `@Value` 手工解析或自写解析方法。
- 取值层面：有无 `trim()` / `trimToEmpty()` / `removeEnd` 等重复清洗，缺省值是否只给一次。
- JSON 层面：是否统一用 `com.jeesite.common.mapper.JsonMapper`；有无 fastjson / fastjson2 / Gson / `new ObjectMapper()` / 手写字符串拼 JSON。
- 日志层面：异常是否带堆栈；是否打印敏感信息；循环内是否刷日志。
- 安全层面：是否有越权入口（缺 `@RequiresPermissions`）；是否直接拼接 SQL 参数。
- 一致性层面：命名（Service/Dao/Controller/表名/字段名）与既有模块风格一致。
