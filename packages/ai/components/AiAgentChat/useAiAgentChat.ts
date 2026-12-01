/**
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 * @author ThinkGem
 */
import { nextTick, onMounted, reactive } from 'vue';
import { useRoute } from 'vue-router';

import { useGlobSetting } from '@jeesite/core/hooks/setting';
import { useMessage } from '@jeesite/core/hooks/web/useMessage';
import { useI18n } from '@jeesite/core/hooks/web/useI18n';
import { router } from '@jeesite/core/router';

import defaultAgentAvatar from '@jeesite/assets/images/logo.png';

import { aiAgentListData } from '@jeesite/ai/api/ai/agent';
import {
  aiAgentChatDelete,
  aiAgentChatFileSave,
  aiAgentChatListPage,
  aiAgentChatMessage,
  aiAgentChatMessagePage,
  aiAgentChatModelList,
  aiAgentChatSave,
  aiAgentChatSaveModel,
} from '@jeesite/ai/api/ai/agentChat';

// 会话置顶权重
export const TOP_WEIGHT = 9999;

// 会话列表每页条数兜底值（实际以后端配置 ai.chat.listPageSize 为准，响应未返回 pageSize 时才用该值）
export const CHAT_LIST_PAGE_SIZE = 100;

// 对话消息每页条数兜底值（实际以后端配置 ai.chat.messagePageSize 为准；
export const CHAT_MESSAGE_PAGE_SIZE = 20;

export interface UseAiAgentChatOptions {
  // 指定智能体（如路由参数中的 id）
  agentId?: string;
  // 抽屉紧凑模式：不做路由同步等页面级行为
  compact?: boolean;
  // 切换智能体时是否同步到路由参数（页面模式）
  syncRoute?: boolean;
  // 是否在 onMounted 时自动初始化智能体与会话
  autoInit?: boolean;
}

/**
 * AI 智能体对话的公共逻辑（页面与抽屉助手共用）
 *
 * - 智能体列表、模型、会话列表、消息、图片上传、工具确认、重新生成等状态与动作；
 * - 通过 props 传递给 AiChatHeader、AiChatSidebar、AiChatMain 等视图组件。
 */
export function useAiAgentChat(options: UseAiAgentChatOptions = {}) {
  const { t } = useI18n('ai.chat');
  const { showMessage, createConfirm } = useMessage();
  const { ctxPath } = useGlobSetting();
  const route = options.syncRoute ? useRoute() : null;

  // ChatMessage 组件实例：由视图组件通过 setMessageApi 注入，避免放进响应式对象
  let messageApi: any = null;
  let ensureConversationTask: Promise<string> | null = null;
  // 会话列表请求序号：切换智能体后丢弃上一次的过期结果
  let chatListSeq = 0;
  // 消息请求序号：切换会话后丢弃上一次的过期结果
  let messageSeq = 0;

  const chat = reactive({
    // ============ 状态 ============
    compact: !!options.compact,
    agentList: [] as Recordable[],
    agentId: options.agentId as string | undefined,
    modelList: [] as Recordable[],
    modelCode: undefined as string | undefined,
    chatList: [] as Recordable[],
    // 会话列表分页状态：当前页码、每页条数（0 表示未知，由后端配置决定）、加载中、是否已加载全部
    chatListPageNo: 1,
    chatListPageSize: 0,
    chatListLoading: false,
    chatListFinished: false,
    conversationIds: [] as string[],
    conversationTitle: '',
    messages: [] as Recordable[],
    // 消息分页状态：当前页码（1 = 最新一页）、每页条数（0 表示未知，由后端配置决定）、
    // 总条数、加载中、是否已加载到最早的消息
    messagePageNo: 0,
    messagePageSize: 0,
    messageCount: 0,
    messageLoading: false,
    messageFinished: false,
    loading: false,
    inputText: '',
    sendBtnHover: false,
    confirmLoadingStepId: '',
    askAnswerLoading: false,
    toolConfirmEnabled: false,
    toolConfirmOpen: false,
    toolConfirmLoading: false,
    alwaysAllowTools: [] as string[],
    uploadDataMap: {} as Recordable,
    uploadFileList: [] as Recordable[],
    uploadLoadTime: 0,
    shortcutValue: null as string | null,
    // 随消息附加给模型的隐藏上下文（如当前可填写表单的字段结构），不显示在用户消息气泡中
    formContext: '',

    // ============ 计算属性 ============
    get conversationId(): string | undefined {
      return this.conversationIds[0];
    },

    get agentOptions() {
      return this.agentList.map((item) => ({ label: item.agentName, value: item.id }));
    },

    get currentAgent(): Recordable | undefined {
      return this.agentList.find((item) => item.id === this.agentId);
    },

    get currentAgentAvatar(): string {
      const avatar = this.currentAgent?.agentAvatar;
      return avatar ? this.getImageUrl({ fileUrl: avatar }) : defaultAgentAvatar;
    },

    get modelOptions() {
      // 只保留对话模型（chat），向量、语音、图片等模型不能用于对话
      const options = this.modelList
        .filter((item) => item.modelType == 'chat')
        .map((item) => ({
          label: item.modelName || item.modelDesc || item.modelCode,
          value: item.modelCode,
        }));
      // 当前模型不在可用列表（如已停用）时补一项，避免下拉直接回显模型编码
      const model = this.currentAgent?.model;
      if (model?.modelCode && !options.some((item) => item.value === model.modelCode)) {
        options.unshift({
          label: model.modelName || model.modelDesc || model.modelCode,
          value: model.modelCode,
        });
      }
      return options;
    },

    // 预设问题：支持换行分隔
    get problems(): string[] {
      return (this.currentAgent?.problem || '')
        .split(/[\r\n]/)
        .map((item: string) => item.trim())
        .filter(Boolean);
    },

    // 快捷指令：输入框工具栏的下拉指令模板
    get shortcutOptions() {
      return (this.currentAgent?.shortcut || '')
        .split(/[\r\n]/)
        .map((item: string) => item.trim())
        .filter(Boolean)
        .map((item: string) => ({ label: item, value: item }));
    },

    get hasMessages(): boolean {
      return this.messages.length > 0;
    },

    // ============ 方法 ============
    setMessageApi(api: any) {
      messageApi = api;
    },

    // 滚动消息列表到底部
    scrollMessages() {
      messageApi?.scrollBottom?.();
    },

    // 初始化：智能体、模型、当前智能体的会话列表
    async init(agentId?: string) {
      const [agentRes, modelRes] = await Promise.all([
        aiAgentListData().catch(() => null),
        // 模型列表接口异常时不阻塞聊天
        aiAgentChatModelList().catch(() => []),
      ]);
      this.agentList = agentRes?.list || [];
      this.modelList = modelRes || [];
      await this.selectAgent(agentId ?? this.agentId);
    },

    // 重新加载智能体列表（编辑智能体后同步）
    async refreshAgents() {
      const res = await aiAgentListData();
      this.agentList = res?.list || [];
      this.modelCode = this.currentAgent?.model?.modelCode;
    },

    // 选中智能体并加载其会话列表
    async selectAgent(agentId?: string) {
      if (agentId && this.agentList.some((item) => item.id === agentId)) {
        this.agentId = agentId;
      } else if (this.agentList.length > 0) {
        this.agentId = this.agentList[0].id;
      }
      this.modelCode = this.currentAgent?.model?.modelCode;
      if (!this.agentId) {
        return;
      }
      this.conversationIds = [];
      this.conversationTitle = '';
      this.messages = [];
      this.uploadFileList = [];
      this.uploadDataMap = {};
      await this.loadChatList();
    },

    /**
     * 加载会话列表（分页）
     * @param pageNo 页码，从 1 开始
     * @param append 是否追加到现有列表（侧栏滚动到底部加载下一页）
     * @param pageSize 指定每页条数，不传时首屏由后端配置决定、翻页沿用上一次响应返回的条数
     */
    async loadChatList(pageNo = 1, append = false, pageSize?: number) {
      if (append && (this.chatListLoading || this.chatListFinished)) {
        return;
      }
      const seq = ++chatListSeq;
      this.chatListLoading = true;
      try {
        const res = await aiAgentChatListPage({
          agentId: this.agentId,
          pageNo,
          // 每页条数由后端配置（ai.chat.listPageSize）控制：首屏不传，翻页沿用响应值
          pageSize: pageSize ?? (pageNo > 1 ? this.chatListPageSize || undefined : undefined),
        }).catch(() => null);
        // 智能体已切换：丢弃过期结果
        if (seq !== chatListSeq) {
          return;
        }
        if (res == null) {
          // 首屏失败清空列表；追加失败保持现状，继续滚动可重试
          if (!append) {
            this.chatList = [];
            this.chatListFinished = true;
          }
          return;
        }
        const list = res.list || [];
        if (append) {
          // 新建会话会插入列表头部导致分页偏移，按编号去重避免出现重复项
          const existIds = new Set(this.chatList.map((chatItem) => chatItem.id));
          this.chatList = this.chatList.concat(list.filter((chatItem) => !existIds.has(chatItem.id)));
        } else {
          this.chatList = list;
        }
        this.chatListPageNo = pageNo;
        this.chatListPageSize = res.pageSize || pageSize || CHAT_LIST_PAGE_SIZE;
        // 空页，或页码已覆盖总条数时，说明已加载全部
        this.chatListFinished = list.length == 0 || pageNo * this.chatListPageSize >= (res.count || 0);
      } finally {
        if (seq === chatListSeq) {
          this.chatListLoading = false;
        }
      }
    },

    // 触底加载下一页会话
    async loadMoreChatList() {
      if (this.chatListLoading || this.chatListFinished) {
        return;
      }
      await this.loadChatList(this.chatListPageNo + 1, true);
    },

    // 置顶、改名后重新加载第一页，按已加载条数取，避免列表回缩
    async reloadChatList() {
      await this.loadChatList(1, false, Math.max(this.chatList.length, this.chatListPageSize || CHAT_LIST_PAGE_SIZE));
    },

    // 切换智能体：清空当前会话
    async handleAgentChange() {
      this.conversationIds = [];
      this.conversationTitle = '';
      this.messages = [];
      this.uploadFileList = [];
      this.uploadDataMap = {};
      this.modelCode = this.currentAgent?.model?.modelCode;
      await this.loadChatList();
      // 同步路由参数，刷新后仍停留在当前智能体
      if (route && this.agentId) {
        router.replace({ path: route.path, query: { ...route.query, id: this.agentId } });
      }
    },

    // 切换模型并保存到智能体
    async handleModelChange() {
      if (!this.agentId || !this.modelCode) {
        return;
      }
      const oldCode = this.currentAgent?.model?.modelCode;
      try {
        const res = await aiAgentChatSaveModel({ id: this.agentId, modelCode: this.modelCode });
        const agent = this.currentAgent;
        if (agent) {
          agent.model = { ...(agent.model || {}), modelCode: this.modelCode };
        }
        showMessage(res?.message || t('模型已切换'));
      } catch {
        // 保存失败时回滚到原模型，避免界面与智能体配置不一致
        this.modelCode = oldCode;
      }
    },

    // 会话是否已有消息（只取 1 条，避免为了判断空会话拉取全部历史）
    async hasChatMessages(conversationId: string): Promise<boolean> {
      const res = await aiAgentChatMessagePage({ conversationId, pageNo: 1, pageSize: 1 }).catch(() => null);
      return (res?.list?.length || 0) > 0;
    },

    // 新建对话
    async handleAdd() {
      if (!this.agentId) {
        showMessage(t('请先选择智能体'));
        return;
      }
      // 已有空会话时不再重复创建，避免产生多个空对话
      const latest = this.chatList[0];
      if (latest && !(await this.hasChatMessages(latest.id))) {
        this.selectConversation(latest);
        showMessage(t('当前已是新对话'));
        return;
      }
      const res = await aiAgentChatSave({ agentId: this.agentId, chatTitle: t('新对话') });
      this.chatList.unshift(res);
      this.selectConversation(res);
    },

    // 确保存在会话（首次提问、图片上传等都需要会话编号），并发调用复用同一个创建过程
    async ensureConversation(): Promise<string> {
      if (this.conversationId) {
        return this.conversationId;
      }
      if (ensureConversationTask) {
        return ensureConversationTask;
      }
      ensureConversationTask = (async () => {
        if (!this.agentId) {
          showMessage(t('请先选择智能体'));
          return '';
        }
        // 复用最近的空会话，避免产生多个空对话
        const latest = this.chatList[0];
        if (latest && !(await this.hasChatMessages(latest.id))) {
          this.selectConversation(latest);
          return this.conversationId || '';
        }
        const res = await aiAgentChatSave({ agentId: this.agentId, chatTitle: t('新对话') });
        this.chatList.unshift(res);
        this.selectConversation(res);
        return this.conversationId || '';
      })().finally(() => {
        ensureConversationTask = null;
      });
      return ensureConversationTask;
    },

    // 只切换会话标识、清空消息与图片预览，不加载历史消息
    selectConversation(item: Recordable) {
      this.conversationIds = [item.id];
      this.conversationTitle = item.chatTitle;
      this.uploadFileList = [];
      this.uploadDataMap = {};
      this.messages = [];
      this.messagePageNo = 0;
      this.messagePageSize = 0;
      this.messageCount = 0;
      this.messageFinished = false;
    },

    /**
     * 加载会话消息（分页，先加载最新一页）
     * @param conversationId 会话编号
     * @param pageNo 从末尾往前的页码，1 表示最新一页
     * @param prepend 是否插入到列表前面（向上滚动加载更早的消息）
     */
    async loadMessages(conversationId?: string, pageNo = 1, prepend = false) {
      conversationId = conversationId || this.conversationId;
      if (!conversationId) {
        this.messages = [];
        this.messageFinished = true;
        return;
      }
      if (prepend && (this.messageLoading || this.messageFinished)) {
        return;
      }
      const seq = ++messageSeq;
      this.messageLoading = true;
      try {
        const res = await aiAgentChatMessagePage({
          conversationId,
          pageNo,
          // 每页条数由后端配置（ai.chat.messagePageSize）控制：首屏不传，翻页沿用响应值
          pageSize: pageNo > 1 ? this.messagePageSize || undefined : undefined,
        }).catch(() => null);
        // 已切换到其它会话：丢弃过期结果
        if (seq !== messageSeq) {
          return;
        }
        if (res == null) {
          // 首屏失败时清空列表；追加失败保持现状，向上滚动可重试
          if (!prepend) {
            this.messages = [];
            this.messageFinished = true;
          }
          return;
        }
        const list = res.list || [];
        // 历史消息兜底：后端已裁剪隐藏上下文，这里再剥一次，避免旧数据把标记显示出来
        const messages = list.map((msg: Recordable) =>
          msg?.messageType == 'USER' && typeof msg.text === 'string' ? { ...msg, text: msg.text } : msg,
        );
        if (prepend) {
          // 按编号去重：新增消息会让分页窗口变化，避免出现重复项
          const existIds = new Set(this.messages.map((msg) => msg.id).filter(Boolean));
          this.messages = messages.filter((msg) => !existIds.has(msg.id)).concat(this.messages);
        } else {
          this.messages = messages;
        }
        this.messagePageNo = pageNo;
        this.messagePageSize = res.pageSize || CHAT_MESSAGE_PAGE_SIZE;
        this.messageCount = res.count || 0;
        // 空页，或页码 × 每页条数 已覆盖总条数时，没有更早的消息了
        this.messageFinished = list.length == 0 || pageNo * this.messagePageSize >= this.messageCount;
      } finally {
        if (seq === messageSeq) {
          this.messageLoading = false;
        }
      }
    },

    // 向上滚动加载更早的消息（倒序翻页）
    async loadMoreMessages() {
      if (this.messageLoading || this.messageFinished) {
        return;
      }
      await this.loadMessages(this.conversationId, this.messagePageNo + 1, true);
    },

    // 切换会话并加载最新一页消息
    async handleSelect(item: Recordable) {
      this.selectConversation(item);
      await this.loadMessages(item.id);
    },

    // 按会话编号切换（下拉选择）
    async handleSelectById(id: string) {
      const item = this.chatList.find((chatItem) => chatItem.id === id);
      if (item) {
        await this.handleSelect(item);
      }
    },

    // 置顶 / 取消置顶会话
    async handleTop(item: Recordable) {
      if (this.loading) {
        return;
      }
      const weight = item.weight == TOP_WEIGHT ? 0 : TOP_WEIGHT;
      await aiAgentChatSave({ id: item.id, weight, agentId: this.agentId });
      await this.reloadChatList();
    },

    // 会话标题改名（edit 为 true 时进入编辑态，由视图聚焦输入框）
    async handleEdit(item: Recordable, edit: boolean) {
      if (this.loading) {
        return;
      }
      item.edit = edit;
      if (!edit && item.chatTitle !== item.oldTitle) {
        delete item.oldTitle;
        await aiAgentChatSave({ id: item.id, chatTitle: item.chatTitle, agentId: this.agentId });
      }
      item.oldTitle = item.chatTitle;
    },

    async handleDelete(item: Recordable, index: number) {
      const res = await aiAgentChatDelete({ id: item.id });
      this.chatList.splice(index, 1);
      showMessage(res?.message);
      this.conversationIds = [''];
      this.conversationTitle = '';
      this.messages = [];
      this.uploadFileList = [];
      this.uploadDataMap = {};
    },

    // 图片地址：上传组件返回的是相对地址，需拼接应用上下文路径
    getImageUrl(file: Recordable) {
      const url = file?.fileUrl || '';
      if (!url || url.startsWith('data:') || url.indexOf('://') > -1) {
        return url;
      }
      return ctxPath + url;
    },

    // 上传图片前，若还没有会话则先创建，保证图片关联到会话ID
    async handleUploadClick() {
      await this.ensureConversation();
    },

    // 删除本地预览的图片（同时解除与会话的关联）
    async handleRemoveUpload(file: Recordable) {
      const conversationId = this.conversationId;
      if (conversationId && file.id) {
        await aiAgentChatFileSave({ id: conversationId, delFileUploadIds: file.id });
      }
      this.uploadFileList = this.uploadFileList.filter((item) => item.id !== file.id);
      this.uploadLoadTime = new Date().getTime();
    },

    // 上传组件内删除图片时，同步移除本地预览
    handleUploadDelete(record: Recordable) {
      this.uploadFileList = this.uploadFileList.filter((item) => item.id !== record.id);
    },

    // 上传图片保存后，将图片与当前会话建立关联，供后端多模态识图读取、切换会话时回显
    async handleUploadChange(dataMap: Recordable, records: Recordable[] = []) {
      const fileList = (records || []).filter((item) => !!item);
      const ids = fileList.map((item) => item.id).filter(Boolean);
      const prevIds = this.uploadFileList.filter((item) => !!item).map((item) => item.id);
      this.uploadFileList = fileList;
      const conversationId = this.conversationId;
      if (!conversationId) {
        return;
      }
      // 本次删除了图片：解除图片与会话的关联
      const delFileUploadIds = dataMap?.['ai-agent-chat__del'];
      if (delFileUploadIds) {
        dataMap['ai-agent-chat__del'] = '';
        await aiAgentChatFileSave({ id: conversationId, delFileUploadIds });
        return;
      }
      // 本次新增了图片：建立图片与会话的关联
      if (ids.length > prevIds.length && prevIds.every((id) => ids.includes(id))) {
        await aiAgentChatFileSave({ id: conversationId, fileUploadIds: ids.join(',') });
      }
    },

    // 快捷指令选中：填入输入框，不直接发送
    handleShortcutChange(value: string) {
      this.shortcutValue = value;
      this.inputText = value || '';
    },

    handleEnter(event: KeyboardEvent) {
      if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
        event.preventDefault();
        if (!this.loading) {
          this.handleSend();
        }
      }
    },

    handleSendOrStop() {
      if (this.loading) {
        messageApi?.stopLoading?.();
        return;
      }
      this.handleSend();
    },

    // 直接发送一段文本（预设问题、表单填充提示词等）
    async sendText(text: string) {
      this.inputText = text;
      await this.handleSend();
    },

    async handleSend() {
      const message = (this.inputText || '').trim();
      if (!message) {
        showMessage(t('请填写你的问题'));
        return;
      }
      if (this.loading) {
        return;
      }
      if (!this.agentId) {
        showMessage(t('请先选择智能体'));
        return;
      }
      // 首次提问：静默准备会话（复用最近的空会话或新建），不加载历史消息
      if (!this.conversationId) {
        await this.ensureConversation();
      }
      if (!this.conversationId) {
        return;
      }
      this.loading = true;
      // 本次提交的图片：随消息一起显示在对话中，提交后清空
      const fileList = this.uploadFileList
        .filter((item) => !!item)
        .map((item) => ({ id: item.id, fileName: item.fileName, fileUrl: item.fileUrl }));
      const params = {
        id: this.conversationId,
        agentId: this.agentId,
        message,
        fileList,
        // 隐藏上下文：让模型一次对话就按可填写表单的字段输出，避免再多问一轮
        context: this.formContext || undefined,
      };
      this.inputText = '';
      try {
        // 首条消息时，用消息内容作为会话标题
        this.chatList
          .filter((item) => item.id == params.id)
          .forEach((item) => {
            if ((item.chatTitle || '').startsWith(t('新对话'))) {
              item.chatTitle = message.substring(0, 30);
              aiAgentChatSave({ id: item.id, chatTitle: item.chatTitle, agentId: this.agentId });
            }
          });
        // 不等待输出：消息已显示在对话中，立即清空输入框上的附件
        const sendTask = messageApi?.sendMessage?.(params);
        this.uploadFileList = [];
        this.uploadDataMap = {};
        await sendTask;
      } finally {
        this.loading = false;
        // 输出完成后解除图片与会话的关联，避免下一条消息再次携带
        await this.clearSentFiles(fileList);
      }
    },

    // 清空已提交的图片：解除与会话的关联，并刷新上传组件
    async clearSentFiles(fileList: Recordable[]) {
      this.uploadFileList = [];
      this.uploadDataMap = {};
      const conversationId = this.conversationId;
      const ids = (fileList || [])
        .filter((item) => !!item)
        .map((item) => item.id)
        .filter(Boolean);
      try {
        if (conversationId && ids.length > 0) {
          await aiAgentChatFileSave({ id: conversationId, delFileUploadIds: ids.join(',') });
        }
      } finally {
        // 即使解绑失败也刷新，服务端为准
        this.uploadLoadTime = new Date().getTime();
      }
    },

    // 重新生成回复：仅助手消息可重新生成；非最后一条时会删除其后的对话，需用户确认
    async handleRegenerate(data: Recordable) {
      if (this.loading || !this.agentId || !this.conversationId) {
        return;
      }
      let message = data?.value;
      let index = Number(data?.index ?? -1);
      if (!(index >= 0)) {
        return;
      }
      // 新生成的回复本地没有编号，先从服务端刷新一次，确保能精确指定要重新生成的回复
      if (message && !message.id) {
        const list = (await aiAgentChatMessage({ conversationId: this.conversationId }).catch(() => [])) || [];
        if (list[index]?.messageType != 'ASSISTANT') {
          index = list.map((item) => item.messageType).lastIndexOf('ASSISTANT');
        }
        this.messages = list;
        // 已取回全部消息，标记分页加载完毕，避免再按页重复追加
        this.messageCount = list.length;
        this.messageFinished = true;
        message = this.messages[index];
        // 等待消息列表同步到聊天组件后再触发，避免组件内仍持有旧数组
        await nextTick();
      }
      if (!message || message.messageType != 'ASSISTANT' || !(index >= 0)) {
        return;
      }
      const params = { id: this.conversationId, agentId: this.agentId, messageId: message.id, index };
      // 重新生成中间回复会丢弃其后的所有对话，需用户确认
      if (index < this.messages.length - 1) {
        createConfirm({
          iconType: 'warning',
          title: t('重新生成'),
          content: t('重新生成该回复将删除其后的对话，是否继续？'),
          // 高于 AI 浮窗（1010），保证确认框不被浮窗遮挡
          zIndex: 2100,
          onOk: () => {
            this.doRegenerate(params);
          },
        });
        return;
      }
      await this.doRegenerate(params);
    },

    async doRegenerate(params: Recordable) {
      this.loading = true;
      try {
        await messageApi?.regenerateMessage?.(params);
      } finally {
        this.loading = false;
      }
    },
  });

  if (options.autoInit !== false) {
    onMounted(() => {
      chat.init();
    });
  }

  return chat;
}

// 对话上下文类型：用于 AiChatHeader、AiChatSidebar、AiChatMain 的 props
export type AiAgentChatContext = ReturnType<typeof useAiAgentChat>;
