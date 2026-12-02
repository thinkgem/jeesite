/**
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 */
package com.jeesite.modules.ai.service;

import com.jeesite.common.collect.ListUtils;
import com.jeesite.common.collect.MapUtils;
import com.jeesite.common.config.Global;
import com.jeesite.common.entity.Page;
import com.jeesite.common.idgen.IdGen;
import com.jeesite.common.io.FileUtils;
import com.jeesite.common.lang.DateUtils;
import com.jeesite.common.lang.ObjectUtils;
import com.jeesite.common.lang.StringUtils;
import com.jeesite.common.mybatis.mapper.query.QueryType;
import com.jeesite.common.service.CrudService;
import com.jeesite.common.service.ServiceException;
import com.jeesite.modules.ai.dao.AiChatDao;
import com.jeesite.modules.ai.entity.AiAgent;
import com.jeesite.modules.ai.entity.AiChat;
import com.jeesite.modules.ai.entity.AiChatMessage;
import com.jeesite.modules.ai.entity.AiModel;
import com.jeesite.modules.ai.factory.tool.event.AiToolConfirmHandler;
import com.jeesite.modules.ai.factory.tool.event.AiToolEventContext;
import com.jeesite.modules.ai.factory.tool.event.AiToolEventRegistry;
import com.jeesite.modules.ai.factory.tool.event.AiToolEventUtils;
import com.jeesite.modules.ai.response.AiChatCompletion;
import com.jeesite.modules.ai.response.AiReasoningContent;
import com.jeesite.modules.ai.utils.AiModelUtils;
import com.jeesite.modules.ai.utils.AiToolContextUtils;
import com.jeesite.modules.file.entity.FileUpload;
import com.jeesite.modules.file.utils.FileUploadUtils;
import com.jeesite.modules.sys.utils.UserUtils;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.content.Media;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI聊天对话 Service
 * <p>
 * 负责对话会话、对话消息上下文、多模态图片，以及同步/流式对话、重新生成回复。
 * 由 {@code AiCoreAutoConfiguration} 注入，业务可通过定义同类型 Bean 覆盖（二开：继承本类并注册 Bean）。
 * @author ThinkGem
 * @version 2026-11-12
 */
public class AiChatService extends CrudService<AiChatDao, AiChat> {

	/** 隐藏上下文的起始标记（如前端附带的可填写表单字段结构） */
	public static final String AI_HIDDEN_CONTEXT_MARK = "=== AI_HIDDEN_CONTEXT ===";

	/** 聊天会话上传图片的业务类型，用于关联、读取多模态识图文件 */
	public static final String BIZ_TYPE_CHAT = "ai-agent-chat";

	/** 对话类型：文本 */
	public static final String CHAT_TYPE_TEXT = "text";

	/** 会话列表每页条数（配置 ai.chat.listPageSize，默认 100） */
	public static final int CHAT_LIST_PAGE_SIZE = Global.getConfigToInteger("ai.chat.listPageSize", "100");

	/** 对话消息每页条数（配置 ai.chat.messagePageSize，默认 20） */
	public static final int CHAT_MESSAGE_PAGE_SIZE = Global.getConfigToInteger("ai.chat.messagePageSize", "20");

	/** 单次对话携带的最大图片数（配置 ai.chat.maxUploadMediaSize，默认 3） */
	public static final int CHAT_MAX_UPLOAD_MEDIA_SIZE = Global.getConfigToInteger("ai.chat.maxUploadMediaSize", "3");

	/** 工具结果中的 Markdown 图片语法：![描述](图片地址) */
	public static final Pattern TOOL_IMAGE_PATTERN = Pattern.compile("!\\[[^\\]\\r\\n]*\\]\\(([^)\\r\\n\\s]+)\\)");

	/** 单次回复最多补发到正文的工具图片数（避免一次生成过多图片刷屏，配置 ai.tool.maxImageSize，默认 5） */
	public static final int TOOL_MAX_IMAGE_SIZE = Global.getConfigToInteger("ai.tool.maxImageSize", "5");

	/** 流式输出空闲超时（秒）：超过该时间没有任何分片即判定上游假死并终止本轮输出（配置 ai.stream.idleTimeout，默认 300，配置 0 表示不限制） */
	public static final int DEFAULT_STREAM_IDLE_TIMEOUT = Global.getConfigToInteger("ai.stream.idleTimeout", "300");

	protected final AiAgentService aiAgentService;
	protected final AiChatMessageService aiChatMessageService;

	/**
	 * 工具执行确认处理器（为空表示不需要确认）
	 * <p>
	 * 由 {@code AiCoreAutoConfiguration} 注入；未注入时工具事件照常下发，只是不产生 confirm_required。
	 */
	protected AiToolConfirmHandler toolConfirmService;

	public void setToolConfirmService(AiToolConfirmHandler toolConfirmService) {
		this.toolConfirmService = toolConfirmService;
	}

	/**
	 * 构造注入
	 * <p>
	 * 模型通过 {@link AiModelUtils} 静态调用，不再注入 AI模型 Service，
	 * 避免与 Utils 中的懒加载 Bean 重复依赖。
	 * @param aiAgentService AI智能体 Service
	 * @param aiChatMessageService AI聊天消息 Service
	 */
	public AiChatService(AiAgentService aiAgentService, AiChatMessageService aiChatMessageService) {
		this.aiAgentService = aiAgentService;
		this.aiChatMessageService = aiChatMessageService;
	}

	// ==================== 对话会话 ====================

	/**
	 * 新建或更新对话会话（会话表）
	 * @param aiChat 会话对象（id 为空则新建；chatTitle 为空则自动生成）
	 */
	@Transactional
	public AiChat saveChatConversation(AiChat aiChat) {
		if (aiChat == null) {
			return null;
		}
		// 会话编号已存在时，必须是当前用户的会话，避免越权修改他人会话
		AiChat chat = StringUtils.isBlank(aiChat.getId())
				? null : checkChatConversation(aiChat.getId());
		boolean isNewRecord = (chat == null);
		if (isNewRecord) {
			chat = new AiChat();
			chat.setId(aiChat.getId());
			chat.setAgentId(aiChat.getAgentId());
			chat.setChatType(StringUtils.defaultIfBlank(aiChat.getChatType(), CHAT_TYPE_TEXT));
			chat.setWeight(aiChat.getWeight() != null ? aiChat.getWeight() : 0);
		} else {
			if (StringUtils.isNotBlank(aiChat.getAgentId())) {
				chat.setAgentId(aiChat.getAgentId());
			}
			// 权重用于会话置顶（999 置顶），未传递时保持原值
			if (aiChat.getWeight() != null) {
				chat.setWeight(aiChat.getWeight());
			}
		}
		if (StringUtils.isNotBlank(aiChat.getChatTitle())) {
			chat.setChatTitle(aiChat.getChatTitle());
		} else if (isNewRecord) {
			chat.setChatTitle("新对话 " + DateUtils.getDateTime());
		}
		save(chat);
		return chat;
	}

	/**
	 * 获取对话会话（仅限本人创建的会话）
	 * @param aiChat 会话（id 为会话编号）
	 */
	public AiChat getChatConversation(AiChat aiChat) {
		if (aiChat == null || StringUtils.isBlank(aiChat.getId())) {
			return null;
		}
		AiChat chat = get(aiChat.getId(), false);
		if (chat == null) {
			return null;
		}
		if (StringUtils.isNotBlank(chat.getCreateBy())
				&& !chat.getCreateBy().equals(UserUtils.getUser().getUserCode())) {
			return null;
		}
		return chat;
	}

	/**
	 * 获取对话会话（仅限本人创建的会话）
	 * @param conversationId 会话编号
	 */
	public AiChat getChatConversation(String conversationId) {
		return StringUtils.isBlank(conversationId)
				? null : getChatConversation(new AiChat(conversationId));
	}

	/**
	 * 校验会话归属：会话必须存在且为当前登录用户创建，否则抛出异常
	 * <p>
	 * 按会话编号操作的方法（读写消息、关联图片、对话、重新生成）都应先经过本方法校验，
	 * 避免通过会话编号越权读取或修改他人的对话。
	 * @param conversationId 会话编号
	 */
	public AiChat checkChatConversation(String conversationId) {
		AiChat chat = getChatConversation(conversationId);
		if (chat == null) {
			throw new ServiceException(text("对话不存在或无权访问：") + conversationId);
		}
		return chat;
	}

	/**
	 * 查询当前用户的对话会话列表
	 * @param aiChat 查询条件（agentId 为空则查询全部）
	 */
	public List<AiChat> findChatConversationList(AiChat aiChat) {
		AiChat where = buildChatConversationWhere(aiChat);
		if (where == null) {
			return ListUtils.newArrayList();
		}
		return findList(where);
	}

	/**
	 * 分页查询当前用户的对话会话列表
	 * @param aiChat 查询条件（agentId 为空则查询全部；分页参数见 {@link AiChat#getPage()}）
	 */
	public Page<AiChat> findChatConversationPage(AiChat aiChat) {
		AiChat where = buildChatConversationWhere(aiChat);
		Page<AiChat> page = aiChat.getPage();
		if (where == null || page == null) {
			return new Page<>();
		}
		// 限制每页条数：未指定或超出上限时取后端配置值 ai.chat.listPageSize
		page.setPageSize(page.getPageSize() > 0 && page.getPageSize() <= CHAT_LIST_PAGE_SIZE
				? page.getPageSize() : CHAT_LIST_PAGE_SIZE);
		where.setPage(page);
		return findPage(where);
	}

	/**
	 * 构造当前用户会话的查询条件
	 * @param aiChat 查询条件（agentId 为空则查询全部）
	 * @return 查询条件，取不到当前用户时返回 null
	 */
	private AiChat buildChatConversationWhere(AiChat aiChat) {
		String userCode = UserUtils.getUser().getUserCode();
		if (StringUtils.isBlank(userCode)) {
			return null;
		}
		AiChat where = new AiChat();
		if (aiChat != null && StringUtils.isNotBlank(aiChat.getAgentId())) {
			where.setAgentId(aiChat.getAgentId());
		}
		// 只查询本人创建的会话
		where.sqlMap().getWhere().and("create_by", QueryType.EQ, userCode);
		return where;
	}

	/**
	 * 查询当前用户的对话会话列表
	 * @param agentId 智能体编号，为空则查询全部
	 */
	public List<AiChat> findChatConversationList(String agentId) {
		AiChat where = new AiChat();
		where.setAgentId(agentId);
		return findChatConversationList(where);
	}

	/**
	 * 删除对话会话（含消息）
	 * @param aiChat 会话（id 为会话编号）
	 */
	@Transactional
	public void deleteChatConversation(AiChat aiChat) {
		// 校验会话归属：不存在或不属于当前用户时抛出异常，避免删除静默成功
		AiChat chat = checkChatConversation(aiChat == null ? null : aiChat.getId());
		AiChatMessage where = new AiChatMessage();
		where.setConvId(chat.getId());
		aiChatMessageService.clearChatMessages(where);
		delete(chat);
	}

	/**
	 * 删除对话会话（含消息）
	 * @param conversationId 会话编号
	 */
	@Transactional
	public void deleteChatConversation(String conversationId) {
		deleteChatConversation(new AiChat(conversationId));
	}

	// ==================== 对话上下文 ====================

	/**
	 * 获取对话消息（Spring AI 消息，最多取最近 {@link #CHAT_MESSAGE_PAGE_SIZE} 条）
	 * @param aiChat 会话（id 为会话编号）
	 */
	public List<Message> getChatMessages(AiChat aiChat) {
		if (aiChat == null || StringUtils.isBlank(aiChat.getId())) {
			return ListUtils.newArrayList();
		}
		// 校验会话归属，避免通过会话编号读取他人对话上下文
		checkChatConversation(aiChat.getId());
		AiChatMessage where = new AiChatMessage();
		where.setConvId(aiChat.getId());
		return toChatMessages(aiChatMessageService.findChatMessageList(where));
	}

	/**
	 * 查询对话消息列表（按创建时间正序，仅限本人会话）
	 * @param conversationId 会话编号
	 * @return 消息列表，会话不存在或不属于当前用户（含他人会话）时返回空列表
	 */
	public List<AiChatMessage> findChatMessageList(String conversationId) {
		// 会话不存在或不属于当前用户（含他人会话）时返回空列表，与 findChatMessagePage 保持一致
		if (StringUtils.isBlank(conversationId) || getChatConversation(conversationId) == null) {
			return ListUtils.newArrayList();
		}
		AiChatMessage where = new AiChatMessage();
		where.setConvId(conversationId);
		return aiChatMessageService.findChatMessageList(where);
	}

	/**
	 * 分页查询对话消息（按创建时间正序，页码从最新一页开始往前翻，仅限本人会话）
	 * <p>
	 * 以最新一条消息为分页终点向前取窗口，最新一页始终是满的（总数不足一页时除外），
	 * 窗口未对齐每页条数时会跨两个正序分页，取回后截取本页数据。
	 * @param conversationId 会话编号
	 * @param pageNo 从末尾往前的页码：1 表示最新一页
	 * @param pageSize 每页条数
	 * @return 分页数据（list 按创建时间正序，count 为总条数，pageNo 为从末尾往前的页码）
	 */
	public Page<AiChatMessage> findChatMessagePage(String conversationId, int pageNo, int pageSize) {
		// 每页条数：未指定或超出上限时取后端配置 ai.chat.messagePageSize
		int size = pageSize > 0 && pageSize <= CHAT_MESSAGE_PAGE_SIZE ? pageSize : CHAT_MESSAGE_PAGE_SIZE;
		int fromEnd = Math.max(pageNo, 1);
		// 会话不存在或不属于当前用户（含他人会话）时，返回空分页
		if (StringUtils.isBlank(conversationId) || getChatConversation(conversationId) == null) {
			return new Page<>(fromEnd, size);
		}
		AiChatMessage where = new AiChatMessage();
		where.setConvId(conversationId);
		where.sqlMap().getOrder().setOrderBy("create_date asc");
		// 先取总条数，再把「从末尾往前的窗口」换算成从前往后的下标区间 [start, end)
		long count = aiChatMessageService.findCount(where);
		Page<AiChatMessage> result = new Page<>(fromEnd, size, count);
		int start = (int) Math.max(0, count - (long) fromEnd * size);
		int end = (int) Math.max(0, count - (long) (fromEnd - 1) * size);
		if (start >= end) {
			// 已经翻到最早一条之前，没有更早的消息了
			return result;
		}
		// 区间未对齐每页条数时（总数不是每页条数的整数倍），会跨两个正序分页
		int firstPageNo = start / size + 1;
		int lastPageNo = (end - 1) / size + 1;
		List<AiChatMessage> list = ListUtils.newArrayList();
		for (int i = firstPageNo; i <= lastPageNo; i++) {
			// 总条数已取到，查询本页数据时不再重复统计
			where.setPage(new Page<>(i, size, Page.COUNT_NOT_COUNT));
			List<AiChatMessage> pageList = aiChatMessageService.findPage(where).getList();
			if (pageList != null && !pageList.isEmpty()) {
				list.addAll(pageList);
			}
		}
		int fromIndex = start - (firstPageNo - 1) * size;
		int toIndex = Math.min(list.size(), fromIndex + (end - start));
		if (fromIndex >= toIndex) {
			return result;
		}
		List<AiChatMessage> pageData = ListUtils.newArrayList();
		pageData.addAll(list.subList(fromIndex, toIndex));
		return new Page<>(fromEnd, size, count, pageData);
	}

	/**
	 * 获取消息的 Token 用量（元数据 JSON）
	 * @param aiChatMessage 消息
	 */
	public Map<String, Object> getChatMessageUsage(AiChatMessage aiChatMessage) {
		return aiChatMessageService.getChatMessageUsage(aiChatMessage);
	}

	/**
	 * 获取消息单价快照中的币种（调用当时的价格配置）
	 * @param aiChatMessage 消息
	 */
	public String getChatMessageCurrency(AiChatMessage aiChatMessage) {
		return aiChatMessageService.getChatMessageCurrency(aiChatMessage);
	}

	/**
	 * 获取消息的深度思考内容（兼容早期存于元数据的数据）
	 * @param aiChatMessage 消息
	 */
	public String getChatMessageReasoningContent(AiChatMessage aiChatMessage) {
		return aiChatMessageService.getChatMessageReasoningContent(aiChatMessage);
	}

	/**
	 * 对话消息转换为 Spring AI 消息（最多取最近 {@link #CHAT_MESSAGE_PAGE_SIZE} 条）
	 * @param list 对话消息列表（按创建时间正序）
	 */
	protected List<Message> toChatMessages(List<AiChatMessage> list) {
		List<Message> messages = ListUtils.newArrayList();
		int fromIndex = Math.max(0, list.size() - CHAT_MESSAGE_PAGE_SIZE);
		for (AiChatMessage chatMessage : list.subList(fromIndex, list.size())) {
			String content = chatMessage.getMsgText();
			if (StringUtils.isBlank(content)) {
				continue;
			}
			String role = chatMessage.getMsgType();
			if (AiChatMessageService.ROLE_SYSTEM.equals(role)) {
				messages.add(new SystemMessage(content));
			} else if (AiChatMessageService.ROLE_ASSISTANT.equals(role)) {
				messages.add(new AssistantMessage(content));
			} else {
				messages.add(new UserMessage(content));
			}
		}
		return messages;
	}

	// ==================== 对话 ====================

	/**
	 * 文本对话
	 * @param aiModel 模型
	 * @param aiChatMessage 用户消息（convId 为空则不保存对话记录）
	 */
	public String chatText(AiModel aiModel, AiChatMessage aiChatMessage) {
		return chatText(AiModelUtils.getChatClient(aiModel), aiModel, aiChatMessage);
	}

	/**
	 * 文本对话
	 * @param aiModel 模型
	 * @param systemPrompt 系统提示词
	 * @param aiChatMessage 用户消息（convId 为空则不保存对话记录）
	 */
	public String chatText(AiModel aiModel, String systemPrompt, AiChatMessage aiChatMessage) {
		return chatText(AiModelUtils.getChatClient(aiModel, systemPrompt), aiModel, aiChatMessage);
	}

	/**
	 * 文本对话（按智能体配置，convId 为空则不保存对话记录）
	 * @param aiAgent 智能体
	 * @param aiChatMessage 用户消息（convId 为空则不保存对话记录）
	 */
	public String chatText(AiAgent aiAgent, AiChatMessage aiChatMessage) {
		AiModel aiModel = aiAgentService.getAgentModel(aiAgent);
		// 按智能体构建 ChatClient（含工具调用与知识库检索）
		return chatText(aiAgentService.getChatClient(aiAgent), aiModel, aiChatMessage);
	}

	/**
	 * 文本对话
	 * @param chatClient ChatClient
	 * @param aiChatMessage 用户消息（convId 为空则不保存对话记录）
	 */
	public String chatText(ChatClient chatClient, AiChatMessage aiChatMessage) {
		return chatText(chatClient, null, aiChatMessage);
	}

	/**
	 * 文本对话（记录本次调用使用的模型与金额，用于历史消息的成本核算）
	 * @param chatClient ChatClient
	 * @param aiModel 模型，可为空
	 * @param aiChatMessage 用户消息（convId 为空则不保存对话记录）
	 */
	protected String chatText(ChatClient chatClient, AiModel aiModel, AiChatMessage aiChatMessage) {
		String conversationId = aiChatMessage.getConvId();
		List<Message> messages = getChatMessages(new AiChat(conversationId));
		messages.add(new UserMessage(aiChatMessage.getMsgText()));
		ChatResponse response = chatClient.prompt().messages(messages).call().chatResponse();
		String answer = getOutputText(response);
		if (StringUtils.isNotBlank(conversationId)) {
			// 保存用户消息，保存后回填编号，作为助手回复的父消息编号
			aiChatMessage.setMsgType(AiChatMessageService.ROLE_USER);
			aiChatMessageService.saveChatMessage(aiChatMessage);
			if (StringUtils.isNotBlank(answer)) {
				AiChatMessage assistantMessage = new AiChatMessage();
				assistantMessage.setConvId(conversationId);
				assistantMessage.setParentId(aiChatMessage.getId());
				assistantMessage.setMsgType(AiChatMessageService.ROLE_ASSISTANT);
				assistantMessage.setModelCode(getModelCode(aiModel));
				assistantMessage.setMsgText(answer);
				aiChatMessageService.setChatUsage(assistantMessage, aiModel,
						aiChatMessageService.getChatUsage(response), getReasoningContent(response));
				aiChatMessageService.saveChatMessage(assistantMessage);
			}
		}
		return answer;
	}

	/**
	 * 流式对话（按智能体配置，保存对话记录）
	 * <p>
	 * 注意：回答内容在流结束时（含取消、异常）保存，调用方无需重复保存。
	 * @param aiAgent 智能体
	 * @param aiChatMessage 用户消息（convId 为空则不保存对话记录）
	 */
	public Flux<ChatResponse> chatStream(AiAgent aiAgent, AiChatMessage aiChatMessage) {
		return chatStream(aiAgent, aiChatMessage, null);
	}

	/**
	 * 流式对话（按智能体配置，保存对话记录），并把本次回复的费用回传
	 * @param aiAgent 智能体
	 * @param aiChatMessage 用户消息（convId 为空则不保存对话记录）
	 * @param costRef 费用回传（可为空）：流式过程中按模型单价算出后写入，供 SSE 分片实时下发
	 */
	public Flux<ChatResponse> chatStream(AiAgent aiAgent, AiChatMessage aiChatMessage,
			AtomicReference<AiChatCompletion.Cost> costRef) {
		AiChat aiChat = new AiChat(aiChatMessage.getConvId());
		List<Message> messages = getChatMessages(aiChat);
		// 本轮提交的图片：先取出，用于多模态识图，并记录到消息上供历史回显（前端提交后会清空会话上的图片关联）
		List<FileUpload> fileUploadList = findChatFileUploadList(aiChat);
		// 识图：将对话上传的图片转换为多模态消息（注意：智能体使用的模型需支持多模态，如 qwen-vl-plus、gpt-4o）
		// 完整内容（含隐藏上下文）优先用于模型推理；消息内容只保存用户原文
		String modelText = StringUtils.isNotEmpty(aiChatMessage.getMsgFullText())
				? aiChatMessage.getMsgFullText() : aiChatMessage.getMsgText();
		messages.add(UserMessage.builder().text(modelText).media(toChatMedia(fileUploadList)).build());
		// 用户消息在流结束时保存（含取消、异常），保存后回填编号，作为助手回复的父消息编号
		aiChatMessage.setMsgType(AiChatMessageService.ROLE_USER);
		aiChatMessageService.setChatMessageFiles(aiChatMessage, fileUploadList);
		return streamChat(aiAgent, messages, aiChatMessage, null, costRef);
	}

	/**
	 * 流式对话（按会话编号，保存对话记录）
	 * @param aiAgent 智能体
	 * @param conversationId 会话编号
	 * @param message 用户消息
	 */
	public Flux<ChatResponse> chatStream(AiAgent aiAgent, String conversationId, String message) {
		return chatStream(aiAgent, conversationId, message, null);
	}

	/**
	 * 流式对话（按会话编号，保存对话记录），并把本次回复的费用回传
	 * @param aiAgent 智能体
	 * @param conversationId 会话编号
	 * @param message 用户消息
	 * @param costRef 费用回传（可为空）：流式过程中按模型单价算出后写入，供 SSE 分片实时下发
	 */
	public Flux<ChatResponse> chatStream(AiAgent aiAgent, String conversationId, String message,
			AtomicReference<AiChatCompletion.Cost> costRef) {
		AiChatMessage aiChatMessage = new AiChatMessage();
		aiChatMessage.setConvId(conversationId);
		// 前端可能在消息末尾附加隐藏上下文（如可填写表单的字段结构），用特殊标记分隔：
		// 只把标记之前的用户原文保存为消息内容，完整内容用于模型推理，避免说明文字入库
		int markIndex = message.indexOf("\n" + AI_HIDDEN_CONTEXT_MARK);
		if (markIndex > -1) {
			aiChatMessage.setMsgText(StringUtils.trim(message.substring(0, markIndex)));
			aiChatMessage.setMsgFullText(message);
		} else {
			aiChatMessage.setMsgText(message);
		}
		return chatStream(aiAgent, aiChatMessage, costRef);
	}

	/**
	 * 重新生成回复（流式）：删除该回复及其之后的对话，基于其父用户消息及之前的历史重新生成
	 * <p>
	 * 注意：回答内容在流结束时（含取消、异常）保存，调用方无需重复保存。
	 * @param aiAgent 智能体
	 * @param aiChatMessage 要重新生成的助手消息（convId 为会话编号，id 为空则取会话最后一条助手消息）
	 */
	public Flux<ChatResponse> regenerateChatStream(AiAgent aiAgent, AiChatMessage aiChatMessage) {
		return regenerateChatStream(aiAgent, aiChatMessage, null, null);
	}

	/**
	 * 重新生成回复（流式），并把本次回复的费用回传
	 * @param aiAgent 智能体
	 * @param aiChatMessage 要重新生成的助手消息（convId 为会话编号，id 为空则取会话最后一条助手消息）
	 * @param context 本轮隐藏上下文（如可填写表单的字段结构），为空时复用首次发送时保存的完整文本
	 * @param costRef 费用回传（可为空）：流式过程中按模型单价算出后写入，供 SSE 分片实时下发
	 */
	public Flux<ChatResponse> regenerateChatStream(AiAgent aiAgent, AiChatMessage aiChatMessage,
			String context, AtomicReference<AiChatCompletion.Cost> costRef) {
		String conversationId = aiChatMessage.getConvId();
		// 校验会话归属，避免通过会话编号删除他人消息并重新生成
		checkChatConversation(conversationId);
		String messageId = aiChatMessage.getId();
		AiChatMessage where = new AiChatMessage();
		where.setConvId(conversationId);
		List<AiChatMessage> list = aiChatMessageService.findChatMessageList(where);
		int index = -1;
		if (StringUtils.isNotBlank(messageId)) {
			for (int i = list.size() - 1; i >= 0; i--) {
				if (messageId.equals(list.get(i).getId())) {
					index = i;
					break;
				}
			}
		} else {
			// 未指定消息时，默认重新生成最后一条助手回复
			for (int i = list.size() - 1; i >= 0; i--) {
				if (AiChatMessageService.ROLE_ASSISTANT.equals(list.get(i).getMsgType())) {
					index = i;
					break;
				}
			}
		}
		if (index < 0) {
			throw new ServiceException("未找到要重新生成的回复消息");
		}
		AiChatMessage assistantMessage = list.get(index);
		if (!AiChatMessageService.ROLE_ASSISTANT.equals(assistantMessage.getMsgType())) {
			throw new ServiceException("只能重新生成助手的回复消息");
		}
		// 定位父用户消息：优先使用 parentId，历史数据（无 parentId）回退为往前最近的一条用户消息
		int userIndex = -1;
		if (StringUtils.isNotBlank(assistantMessage.getParentId())) {
			for (int i = index - 1; i >= 0; i--) {
				if (assistantMessage.getParentId().equals(list.get(i).getId())) {
					userIndex = i;
					break;
				}
			}
		}
		if (userIndex < 0) {
			for (int i = index - 1; i >= 0; i--) {
				if (AiChatMessageService.ROLE_USER.equals(list.get(i).getMsgType())) {
					userIndex = i;
					break;
				}
			}
		}
		if (userIndex < 0) {
			throw new ServiceException("未找到该回复对应的用户消息");
		}
		AiChatMessage userMessage = list.get(userIndex);
		// 被替换的旧回复及其之后的对话：新回复保存成功后再删除，避免取消生成时丢失历史
		List<AiChatMessage> discardMessages = ListUtils.newArrayList(list.subList(index, list.size()));
		// 上下文取该用户消息及之前的对话；图片（多模态识图）随本轮重新生成一并携带
		List<Message> messages = toChatMessages(list.subList(0, userIndex + 1));
		List<Media> media = getChatMedia(new AiChat(conversationId));
		// 重新生成时同样要带上隐藏上下文（如可填写表单的字段结构），否则模型不知道按表单字段输出；
		// 前端未重传时复用首次发送时保存的完整文本（历史消息只保存用户原文，不能直接拿来推理）
		String userText = StringUtils.defaultString(userMessage.getMsgFullText());
		if (StringUtils.isBlank(userText)) {
			userText = StringUtils.defaultString(userMessage.getMsgText());
		}
		if (StringUtils.isNotBlank(context)) {
			userText = StringUtils.defaultString(userMessage.getMsgText())
					+ "\n" + AI_HIDDEN_CONTEXT_MARK + "\n" + context;
		}
		if (!messages.isEmpty() && messages.get(messages.size() - 1) instanceof UserMessage) {
			UserMessage.Builder builder = UserMessage.builder().text(userText);
			if (!media.isEmpty()) {
				builder.media(media);
			}
			messages.set(messages.size() - 1, builder.build());
		}
		// 用户消息已存在（有编号），保存助手回复时直接关联该编号
		return streamChat(aiAgent, messages, userMessage, discardMessages, costRef);
	}

	/**
	 * 重新生成回复（流式，按会话编号）
	 * @param aiAgent 智能体
	 * @param conversationId 会话编号
	 * @param messageId 要重新生成的助手消息编号，为空则取会话最后一条助手消息
	 */
	public Flux<ChatResponse> regenerateChatStream(AiAgent aiAgent, String conversationId, String messageId) {
		return regenerateChatStream(aiAgent, conversationId, messageId, null, null);
	}

	/**
	 * 重新生成回复（流式，按会话编号），并把本次回复的费用回传
	 * @param aiAgent 智能体
	 * @param conversationId 会话编号
	 * @param messageId 要重新生成的助手消息编号，为空则取会话最后一条助手消息
	 * @param context 本轮隐藏上下文（如可填写表单的字段结构），为空时复用首次发送时保存的完整文本
	 * @param costRef 费用回传（可为空）：流式过程中按模型单价算出后写入，供 SSE 分片实时下发
	 */
	public Flux<ChatResponse> regenerateChatStream(AiAgent aiAgent, String conversationId, String messageId,
			String context, AtomicReference<AiChatCompletion.Cost> costRef) {
		AiChatMessage aiChatMessage = new AiChatMessage(messageId);
		aiChatMessage.setConvId(conversationId);
		return regenerateChatStream(aiAgent, aiChatMessage, context, costRef);
	}

	/**
	 * 流式对话（内部）：对话结束后保存助手回复，并关联其父用户消息
	 * @param aiAgent 智能体
	 * @param messages 发送给模型的消息（含本轮用户消息）
	 * @param userMessage 本轮用户消息（编号为空则保存；为空则不保存用户消息）
	 * @param discardMessages 新回复保存成功后需要删除的旧消息（重新生成时传入）
	 * @param costRef 费用回传（可为空）：用量到达时按模型单价算出后写入
	 */
	protected Flux<ChatResponse> streamChat(AiAgent aiAgent, List<Message> messages,
			AiChatMessage userMessage, List<AiChatMessage> discardMessages,
			AtomicReference<AiChatCompletion.Cost> costRef) {
		AiModel aiModel = aiAgentService.getAgentModel(aiAgent);
		// 本轮运行编号：工具执行线程可能不在当前 Reactor 上下文内，工具事件按它回传
		String runId = IdGen.nextId();
		// 按智能体构建 ChatClient（含工具调用与知识库检索），工具回调绑定本轮运行编号
		ChatClient chatClient = aiAgentService.getChatClient(aiAgent, runId);
		// 记录本次调用实际使用的模型（智能体后续切换模型不影响历史消息的成本核算）
		String modelCode = getModelCode(aiModel);
		String conversationId = userMessage != null ? userMessage.getConvId() : null;
		StringBuilder answer = new StringBuilder();
		// Token 用量可能在首个或最后一个分片，取最后一次有效值
		AtomicReference<Map<String, Object>> usageRef = new AtomicReference<>();
		// 深度思考内容（跨分片累积），流结束时保存到消息的思考内容字段，供历史消息回显
		AtomicReference<String> reasoningRef = new AtomicReference<>(StringUtils.EMPTY);
		// 已记录的思考内容长度：思考分片按偏移量记入执行块，历史消息据此还原多阶段顺序
		AtomicInteger reasoningLengthRef = new AtomicInteger();
		// 执行块顺序（思考 / 工具 / 正文 / 任务）：按实际发生顺序记录，历史消息按此顺序渲染
		List<Map<String, Object>> segments = ListUtils.newArrayList();
		// 工具事件上下文（工具步骤、任务列表），流结束时随消息保存，供历史消息回显
		AtomicReference<AiToolEventContext> eventRef = new AtomicReference<>();
		// 最后一个模型分片：补发的正文分片沿用它，保证尾块仍携带 Token 用量等元数据
		AtomicReference<ChatResponse> lastResponseRef = new AtomicReference<>();
		// 累积器放 defer 内，保证每次订阅（含重新订阅）都从空开始
		Flux<ChatResponse> flux = Flux.defer(() -> {
			StringBuilder reasoning = new StringBuilder();
			return chatClient.prompt().messages(messages).stream().chatResponse()
				// 深度思考：将各模型原生的思考字段统一归一化为本分片增量，随流下发给前端
				.map(response -> AiReasoningContent.normalize(response, reasoning))
				.doOnNext(response -> reasoningRef.set(reasoning.toString()));
		});
		Flux<ChatResponse> merged = mergeToolEvents(flux, runId, eventRef);
		// 空闲超时：上游长时间没有任何分片（模型连接假死、provider 侧中断但连接不断开）时主动终止。
		// 没有这道保护，SSE 会一直挂着既不结束也不报错，前端只能一直等到它自己的超时
		if (DEFAULT_STREAM_IDLE_TIMEOUT > 0) {
			merged = merged.timeout(Duration.ofSeconds(DEFAULT_STREAM_IDLE_TIMEOUT));
		}
		return merged
			// 异常转为可读提示，避免前端只显示通用错误：
			//  - 空闲超时（TimeoutException）的原始信息对用户没有意义；
			//  - 配置类异常（如工具名称重复）需要指出具体原因
			.onErrorMap(e -> {
				if (e instanceof TimeoutException) {
					return new ServiceException(Global.getText("模型响应超时，长时间未收到数据，请稍后重试"), e);
				}
				String message = e.getMessage();
				if (message != null && message.contains("Multiple tools with the same name")) {
					return new ServiceException("工具名称重复，请在智能体中去掉重复选择的工具或 MCP 服务", e);
				}
				return e;
			})
			// 流中断（模型连接被断开、provider 异常、上游超时等）留下可定位的日志，
			// 否则前端只表现为「输出到一半就停了」，无从排查
			.doOnError(e -> logger.error("AI 流式输出中断：runId={}，conversationId={}，{}", runId, conversationId,
					e.getMessage(), e))
			.doOnNext(response -> {
				// 多阶段执行顺序：思考、工具、正文、任务按实际发生顺序记入执行块
				appendReasoningSegment(segments, reasoningLengthRef, reasoningRef.get());
				String text = getOutputText(response);
				// 工具事件分片的正文是带标记的事件载荷，不能计入回答内容。
				// 注意：只能用 isNotEmpty，不能用 isNotBlank：流式输出中换行常单独成为一个分片
				// （如 "\n"），按空白过滤会把正文里的单个换行整片丢掉，保存后消息被压成一行。
				if (StringUtils.isNotEmpty(text) && !AiToolEventUtils.isEventText(text)) {
					int textStart = answer.length();
					answer.append(text);
					appendChatSegment(segments, "text", textStart, answer.length(), null);
				}
				// 工具事件：记录工具块位置（同一轮内连续调用归入同一块）
				if (AiToolEventUtils.isEventText(text)) {
					appendToolEventSegment(segments, text);
				}
				// 记录最后一个模型分片（事件分片除外），补发分片沿用它保留用量元数据
				if (!AiToolEventUtils.isEventText(text)) {
					lastResponseRef.set(response);
				}
				Map<String, Object> usage = aiChatMessageService.getChatUsage(response);
				if (usage != null) {
					usageRef.set(usage);
					// 金额随流实时下发：按本次调用的模型单价即时计算，口径与保存历史消息时一致
					if (costRef != null) {
						costRef.set(aiChatMessageService.getChatCost(usage, aiModel));
					}
				}
			})
			// 工具生成的图片强制回显：模型常把工具结果当数据做总结，不原样输出 Markdown 图片，
			// 导致图片只出现在工具卡片里。这里在流结束前把工具结果中的图片补进正文，
			// 已由模型输出过的图片不重复补发（保存消息时正文也包含补发内容）。
			.concatWith(Flux.defer(() -> {
				String images = buildToolImageText(eventRef.get(), answer.toString());
				if (StringUtils.isEmpty(images)) {
					return Flux.<ChatResponse>empty();
				}
				answer.append(images);
				return Flux.just(buildTextResponse(images, lastResponseRef.get()));
			}))
			.doFinally(signalType -> {
				if (StringUtils.isNotBlank(conversationId)) {
					try {
						// 保存用户消息（重新生成时用户消息已存在），保存后回填编号，作为助手回复的父消息编号
						if (userMessage != null && StringUtils.isBlank(userMessage.getId())) {
							aiChatMessageService.saveChatMessage(userMessage);
						}
						if (!answer.isEmpty()) {
							AiChatMessage assistantMessage = new AiChatMessage();
							assistantMessage.setConvId(conversationId);
							assistantMessage.setParentId(userMessage != null ? userMessage.getId() : null);
							assistantMessage.setMsgType(AiChatMessageService.ROLE_ASSISTANT);
							assistantMessage.setModelCode(modelCode);
							assistantMessage.setMsgText(answer.toString());
							aiChatMessageService.setChatUsage(assistantMessage, aiModel,
									usageRef.get(), reasoningRef.get());
							// 工具步骤与任务列表随消息保存，历史消息据此回显已执行的工具与任务进度
							AiToolEventContext eventContext = eventRef.get();
							if (eventContext != null) {
								aiChatMessageService.setChatMessageToolSteps(assistantMessage, eventContext.getSteps());
								aiChatMessageService.setChatMessageTaskList(assistantMessage, eventContext.getTaskList());
							}
							// 执行块顺序随消息保存：历史消息按原来的「思考 → 工具 → 正文」顺序回显
							aiChatMessageService.setChatMessageSegments(assistantMessage, segments);
							aiChatMessageService.saveChatMessage(assistantMessage);
							// 重新生成成功：删除被替换的旧回复及其之后的对话
							if (discardMessages != null) {
								for (AiChatMessage discardMessage : discardMessages) {
									aiChatMessageService.delete(discardMessage);
								}
							}
						}
						// 一轮对话结束后刷新会话更新时间（不随每条消息更新，避免频繁写库）
						touchChatUpdateDate(conversationId);
					} catch (Exception e) {
						logger.error("保存对话消息失败：{}", e.getMessage(), e);
					}
				}
			})
			// 工具调用的会话同步：流式输出在异步线程执行，工具方法无法取到当前登录用户，
			// 这里（请求线程）把当前会话用户写入 Reactor 上下文，供 AiToolSubjectAspect 绑定
			.contextWrite(AiToolContextUtils.contextWrite());
	}

	/**
	 * 把工具调用事件与模型输出汇聚为同一条有序流，并回传事件上下文
	 * <p>
	 * 工具在模型流的异步线程中执行，无法直接把事件写进 SSE 流；这里为每轮对话创建一个
	 * {@link Sinks.Many} 作为唯一出口，模型分片与工具事件（tool_call / tool_result /
	 * confirm_required / task_list）都写入该 sink，前端据此按实际发生顺序渲染
	 * （思考 → 工具调用 → 工具结果 → 正文）。
	 * <p>
	 * 事件上下文按运行编号注册，工具执行时由回调包装器查表获取
	 * （工具调用可能被调度到独立线程池，Reactor 上下文不保证可达）。
	 * @param source 模型输出流
	 * @param runId 本轮运行编号
	 * @param eventRef 事件上下文引用（流结束时用于读取工具步骤与任务列表）
	 */
	protected Flux<ChatResponse> mergeToolEvents(Flux<ChatResponse> source, String runId,
			AtomicReference<AiToolEventContext> eventRef) {
		return Flux.defer(() -> {
			Sinks.Many<ChatResponse> sink = Sinks.many().unicast().onBackpressureBuffer();
			AiToolEventContext eventContext = new AiToolEventContext(runId, sink, toolConfirmService);
			eventRef.set(eventContext);
			// 注册事件上下文：工具回调据此下发 tool_call / tool_result / confirm_required
			AiToolEventRegistry.register(runId, eventContext);
			if (logger.isDebugEnabled()) {
				logger.debug("工具事件通道已建立：runId={}，确认处理器={}", runId,
						toolConfirmService != null ? "已注入" : "未注入（不会出现确认框）");
			}
			// 手动订阅：模型流在异步线程执行，需把事件上下文与登录会话一起写入上游上下文；
			// 分片统一通过 emitResponse 串行写入，与工具事件共用同一把锁避免并发丢数据。
			// 结束信号同样交给事件上下文串行写入并重试：unicast sink 并发写入时
			// tryEmitComplete/tryEmitError 只是返回失败而不抛异常，静默失败会导致
			// 下游 SSE 永远不结束（既没有 finish_reason，也没有 [DONE]），前端表现为卡死
			Disposable disposable = source
					.contextWrite(AiToolContextUtils.contextWrite())
					.contextWrite(AiToolEventUtils.eventWrite(eventContext))
					.subscribe(eventContext::emitResponse, eventContext::emitError, eventContext::emitComplete);
			// 流结束（完成、异常、取消）时移除注册，避免内存泄漏
			return sink.asFlux()
					.doOnCancel(disposable::dispose)
					.doFinally(signal -> AiToolEventRegistry.remove(runId));
		});
	}

	/**
	 * 记录深度思考块
	 * <p>
	 * 思考内容已累计存于消息的思考字段，这里只记录其在字段中的偏移范围：
	 * 任务方向确认后模型继续思考时会形成新的块，历史消息据此按发生顺序展示多阶段思考。
	 * @param segments 执行块列表
	 * @param reasoningLength 已记录的思考内容长度
	 * @param reasoning 当前累计的思考内容
	 */
	protected void appendReasoningSegment(List<Map<String, Object>> segments,
			AtomicInteger reasoningLength, String reasoning) {
		int end = reasoning == null ? 0 : reasoning.length();
		int start = reasoningLength.get();
		if (end <= start) {
			return;
		}
		appendChatSegment(segments, "thinking", start, end, null);
		reasoningLength.set(end);
	}

	/**
	 * 记录工具事件对应的执行块
	 * <p>
	 * 同一轮内连续的工具调用（调用、结果、确认）归入同一块，中间出现思考或正文时另起一块，
	 * 历史消息据此还原工具调用在时间线中的位置。
	 * @param segments 执行块列表
	 * @param text 事件分片正文
	 */
	@SuppressWarnings("unchecked")
	protected void appendToolEventSegment(List<Map<String, Object>> segments, String text) {
		Map<String, Object> event = AiToolEventUtils.decodeEvent(text);
		if (event == null) {
			return;
		}
		String key = ObjectUtils.toString(event.get("key"));
		Map<String, Object> data = event.get("data") instanceof Map<?, ?> dataMap
				? (Map<String, Object>) dataMap : null;
		if (AiToolEventUtils.META_TOOL_CALL.equals(key) || AiToolEventUtils.META_TOOL_RESULT.equals(key)
				|| AiToolEventUtils.META_CONFIRM.equals(key)) {
			String toolCallId = data == null ? null : ObjectUtils.toString(data.get("toolCallId"));
			if (StringUtils.isBlank(toolCallId) && data != null) {
				toolCallId = ObjectUtils.toString(data.get("tool_call_id"));
			}
			if (StringUtils.isBlank(toolCallId) && data != null) {
				toolCallId = ObjectUtils.toString(data.get("id"));
			}
			appendChatSegment(segments, "tool", 0, 0, toolCallId);
		} else if (AiToolEventUtils.META_TASK_LIST.equals(key)) {
			appendChatSegment(segments, "task", 0, 0, null);
		}
	}

	/**
	 * 追加执行块
	 * <p>
	 * 思考、正文的连续分片并入上一块（只扩展结束偏移），连续的工具调用并入上一工具块；
	 * 类型发生变化时新开一块，形成「思考 → 工具 → 任务 → 正文 → 思考 …」的时间线。
	 * @param segments 执行块列表
	 * @param type 块类型：thinking、text、tool、task
	 * @param start 思考 / 正文的起始偏移
	 * @param end 思考 / 正文的结束偏移（不含）
	 * @param stepId 工具步骤编号（工具块使用）
	 */
	@SuppressWarnings("unchecked")
	protected void appendChatSegment(List<Map<String, Object>> segments, String type,
			int start, int end, String stepId) {
		// 同一工具步骤只记一次：调用、确认、结果事件可能被任务列表等其它块隔开，
		// 若按事件逐条记录，历史消息会把同一个工具卡片渲染成多块
		if ("tool".equals(type) && StringUtils.isNotBlank(stepId)) {
			for (Map<String, Object> segment : segments) {
				if (!"tool".equals(segment.get("type"))) {
					continue;
				}
				List<String> stepIds = (List<String>) segment.get("stepIds");
				if (stepIds != null && stepIds.contains(stepId)) {
					return;
				}
			}
		}
		Map<String, Object> last = segments.isEmpty() ? null : segments.get(segments.size() - 1);
		if (last != null && type.equals(last.get("type"))) {
			if ("tool".equals(type)) {
				List<String> stepIds = (List<String>) last.get("stepIds");
				if (stepIds == null) {
					stepIds = ListUtils.newArrayList();
					last.put("stepIds", stepIds);
				}
				if (StringUtils.isNotBlank(stepId) && !stepIds.contains(stepId)) {
					stepIds.add(stepId);
				}
				return;
			}
			if ("task".equals(type)) {
				return;
			}
			last.put("end", end);
			return;
		}
		// 任务面板只保留第一次出现的位置，后续进度更新复用同一块
		if ("task".equals(type)) {
			for (Map<String, Object> segment : segments) {
				if ("task".equals(segment.get("type"))) {
					return;
				}
			}
		}
		Map<String, Object> segment = MapUtils.newLinkedHashMap();
		segment.put("type", type);
		if ("tool".equals(type)) {
			List<String> stepIds = ListUtils.newArrayList();
			if (StringUtils.isNotBlank(stepId)) {
				stepIds.add(stepId);
			}
			segment.put("stepIds", stepIds);
		} else if (!"task".equals(type)) {
			segment.put("start", start);
			segment.put("end", end);
		}
		segments.add(segment);
	}

	/**
	 * 刷新会话更新时间（一轮对话结束后调用一次）
	 * <p>
	 * 会话列表按更新时间排序，可体现最近对话。
	 * @param conversationId 会话编号
	 */
	protected void touchChatUpdateDate(String conversationId) {
		try {
			AiChat aiChat = get(conversationId);
			// 全量更新，避免部分字段（如 isUpdateForce 列）被置空
			if (aiChat != null && !aiChat.getIsNewRecord()) {
				update(aiChat);
			}
		} catch (Exception e) {
			logger.warn("更新会话更新时间失败：{}，{}", conversationId, e.getMessage());
		}
	}

	/**
	 * 提取响应文本
	 * @param response 响应
	 */
	protected String getOutputText(ChatResponse response) {
		if (response != null && response.getResult() != null
				&& response.getResult().getOutput() != null) {
			return response.getResult().getOutput().getText();
		}
		return null;
	}

	/**
	 * 提取响应的深度思考内容
	 * @param response 响应
	 */
	public String getReasoningContent(ChatResponse response) {
		if (response == null || response.getResult() == null) {
			return StringUtils.EMPTY;
		}
		return AiReasoningContent.getReasoningContent(response.getResult().getOutput());
	}

	/**
	 * 把普通文本包装为一条模型响应分片（用于后端补发正文，如工具生成的图片）
	 * @param text 要下发的正文增量
	 * @param base 参照分片（沿用其元数据，如 Token 用量；可为空）
	 */
	protected ChatResponse buildTextResponse(String text, ChatResponse base) {
		AssistantMessage message = AssistantMessage.builder().content(text).build();
		ChatResponse.Builder builder = ChatResponse.builder();
		if (base != null) {
			// 补发分片位于流末尾，会成为尾块：沿用上一分片的元数据，避免 Token 用量丢失
			builder = builder.from(base);
		}
		return builder.generations(ListUtils.newArrayList(new Generation(message))).build();
	}

	/**
	 * 收集本轮工具结果中的图片 Markdown，供补发到正文
	 * <p>
	 * 生图等工具返回的是 {@code ![描述](地址)}，需要模型原样输出才能显示；模型经常只做文字总结，
	 * 图片就只能停留在工具卡片里。这里在流结束前统一补发，已由模型输出过的图片不重复补发。
	 * @param eventContext 本轮工具事件上下文（为空表示没有工具步骤）
	 * @param answer 模型已输出的正文
	 * @return 需要补发的图片 Markdown（每张图片独占一行，无图片时为空串）
	 */
	protected String buildToolImageText(AiToolEventContext eventContext, String answer) {
		if (eventContext == null) {
			return StringUtils.EMPTY;
		}
		StringBuilder text = new StringBuilder();
		int count = 0;
		for (Map<String, Object> step : eventContext.getSteps()) {
			Object result = step.get("result");
			if (!(result instanceof String) || StringUtils.isBlank((String) result)) {
				continue;
			}
			Matcher matcher = TOOL_IMAGE_PATTERN.matcher((String) result);
			while (matcher.find()) {
				if (count >= TOOL_MAX_IMAGE_SIZE) {
					return text.toString();
				}
				String url = matcher.group(1);
				// 正文已有该图片（模型按工具描述原样输出过），或本轮已补发过：跳过
				if (containsImageUrl(answer, url) || text.indexOf(url) > -1) {
					continue;
				}
				// 首张图片前空一行，保证在 Markdown 中成为独立段落
				text.append(count == 0 ? "\n\n" : "\n").append(matcher.group());
				count++;
			}
		}
		return text.length() > 0 ? text.append("\n").toString() : StringUtils.EMPTY;
	}

	/**
	 * 正文是否已包含该图片地址
	 * <p>
	 * 模型可能改写地址（如补全域名、改为相对路径），因此除完整地址外再按文件名比对
	 * （文件服务器上的文件名带唯一编码，不会误判）。
	 * @param answer 模型已输出的正文
	 * @param url 工具返回的图片地址
	 */
	protected boolean containsImageUrl(String answer, String url) {
		if (StringUtils.isEmpty(answer) || StringUtils.isBlank(url)) {
			return false;
		}
		if (answer.contains(url)) {
			return true;
		}
		String fileName = url.substring(url.lastIndexOf('/') + 1);
		return StringUtils.isNotEmpty(fileName) && answer.contains(fileName);
	}

	// ==================== 对话图片（多模态识图） ====================

	/**
	 * 保存上传图片与聊天会话的关系，供后端多模态识图读取、以及切换会话时回显
	 * @param conversationId 会话编号
	 * @param fileUploadIds 新增的图片编号（多个逗号分隔）
	 * @param delFileUploadIds 删除的图片编号（多个逗号分隔）
	 */
	public void saveChatFile(String conversationId, String fileUploadIds, String delFileUploadIds) {
		if (StringUtils.isBlank(conversationId)) {
			throw new ServiceException(text("对话编号不能为空"));
		}
		// 校验会话归属，避免把图片关联到他人会话或删除他人会话的图片
		checkChatConversation(conversationId);
		FileUploadUtils.saveFileUpload(conversationId, BIZ_TYPE_CHAT, fileUploadIds, delFileUploadIds);
	}

	/**
	 * 获取对话上传的图片文件（按上传倒序，最多取最近 {@link #CHAT_MAX_UPLOAD_MEDIA_SIZE} 张，避免 token 消耗过大）
	 * @param aiChat 会话（id 为会话编号）
	 */
	protected List<FileUpload> findChatFileUploadList(AiChat aiChat) {
		List<FileUpload> fileUploadList = new ArrayList<>();
		if (aiChat == null || StringUtils.isBlank(aiChat.getId())) {
			return fileUploadList;
		}
		fileUploadList.addAll(FileUploadUtils.findFileUpload(aiChat.getId(), BIZ_TYPE_CHAT));
		fileUploadList.sort(Comparator.comparing(FileUpload::getId,
				Comparator.nullsLast(Comparator.reverseOrder())));
		if (fileUploadList.size() > CHAT_MAX_UPLOAD_MEDIA_SIZE) {
			return new ArrayList<>(fileUploadList.subList(0, CHAT_MAX_UPLOAD_MEDIA_SIZE));
		}
		return fileUploadList;
	}

	/**
	 * 获取对话上传的图片（按上传倒序，最多取最近 {@link #CHAT_MAX_UPLOAD_MEDIA_SIZE} 张，避免 token 消耗过大）
	 * @param aiChat 会话（id 为会话编号）
	 */
	protected List<Media> getChatMedia(AiChat aiChat) {
		return toChatMedia(findChatFileUploadList(aiChat));
	}

	/**
	 * 图片文件转换为多模态媒体
	 * @param fileUploadList 图片文件列表
	 */
	protected List<Media> toChatMedia(List<FileUpload> fileUploadList) {
		List<Media> media = ListUtils.newArrayList();
		for (FileUpload fileUpload : fileUploadList) {
			if (fileUpload.getFileEntity() == null) {
				continue;
			}
			File file = new File(fileUpload.getFileEntity().getFileRealPath());
			MediaType mediaType = MediaType.parseMediaType(FileUtils.getContentType(file.getName()));
			media.add(Media.builder().mimeType(mediaType).data(new FileSystemResource(file)).build());
		}
		return media;
	}

	/**
	 * 获取消息携带的图片或文件（消息元数据 JSON，记录本轮提交的文件，供历史消息回显）
	 * @param aiChatMessage 消息
	 */
	public List<Map<String, Object>> getChatMessageFiles(AiChatMessage aiChatMessage) {
		return aiChatMessageService.getChatMessageFiles(aiChatMessage);
	}

	/**
	 * 获取消息的已执行工具步骤（元数据 JSON，历史消息回显）
	 * @param aiChatMessage 消息
	 */
	public List<Map<String, Object>> getChatMessageToolSteps(AiChatMessage aiChatMessage) {
		return aiChatMessageService.getChatMessageToolSteps(aiChatMessage);
	}

	/**
	 * 获取消息的任务列表（元数据 JSON，历史消息回显）
	 * @param aiChatMessage 消息
	 */
	public List<Map<String, Object>> getChatMessageTaskList(AiChatMessage aiChatMessage) {
		return aiChatMessageService.getChatMessageTaskList(aiChatMessage);
	}

	/**
	 * 获取消息的执行块顺序（元数据 JSON，历史消息回显多阶段思考）
	 * @param aiChatMessage 消息
	 */
	public List<Map<String, Object>> getChatMessageSegments(AiChatMessage aiChatMessage) {
		return aiChatMessageService.getChatMessageSegments(aiChatMessage);
	}

	// ==================== 私有方法 ====================

	/**
	 * 获取模型编码（记录到消息上，用于历史消息的成本核算）
	 * @param aiModel 模型，可为空
	 */
	protected String getModelCode(AiModel aiModel) {
		return aiModel != null ? aiModel.getModelCode() : null;
	}

	/**
	 * 获取单条数据
	 * @param aiChat 主键
	 */
	@Override
	public AiChat get(AiChat aiChat) {
		return super.get(aiChat);
	}

	/**
	 * 查询列表数据
	 * @param aiChat 查询条件
	 */
	@Override
	public List<AiChat> findList(AiChat aiChat) {
		return super.findList(aiChat);
	}

	/**
	 * 查询分页数据
	 * @param aiChat 查询条件
	 * @param aiChat page 分页对象
	 */
	@Override
	public Page<AiChat> findPage(AiChat aiChat) {
		return super.findPage(aiChat);
	}

	/**
	 * 保存数据（插入或更新）
	 * @param aiChat 数据对象
	 */
	@Override
	@Transactional
	public void save(AiChat aiChat) {
		if (aiChat.getIsNewRecord()){
			dao.insert(aiChat);
		}else{
			dao.update(aiChat);
		}
	}

	/**
	 * 更新状态
	 * @param aiChat 数据对象
	 */
	@Override
	@Transactional
	public void updateStatus(AiChat aiChat) {
		if (StringUtils.isBlank(aiChat.getId())){
			return;
		}
		dao.updateStatus(aiChat);
	}

	/**
	 * 删除数据
	 * @param aiChat 数据对象
	 */
	@Override
	@Transactional
	public void delete(AiChat aiChat) {
		if (StringUtils.isBlank(aiChat.getId())){
			return;
		}
		dao.delete(aiChat);
	}

}
