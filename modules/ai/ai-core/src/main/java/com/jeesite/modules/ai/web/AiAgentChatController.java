/**
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 */
package com.jeesite.modules.ai.web;

import com.jeesite.common.collect.ListUtils;
import com.jeesite.common.collect.MapUtils;
import com.jeesite.common.config.Global;
import com.jeesite.common.entity.Page;
import com.jeesite.common.lang.StringUtils;
import com.jeesite.common.service.ServiceException;
import com.jeesite.common.web.BaseController;
import com.jeesite.modules.ai.entity.AiAgent;
import com.jeesite.modules.ai.entity.AiChat;
import com.jeesite.modules.ai.entity.AiChatMessage;
import com.jeesite.modules.ai.entity.AiModel;
import com.jeesite.modules.ai.response.AiChatCompletion;
import com.jeesite.modules.ai.service.AiAgentService;
import com.jeesite.modules.ai.service.AiChatMessageService;
import com.jeesite.modules.ai.service.AiChatService;
import com.jeesite.modules.ai.utils.AiModelUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * AI智能体对话 Controller
 * <p>
 * 接口参数均为 query 参数，与前端 defHttp.post({ params }) 保持一致。
 * @author ThinkGem
 * @version 2025-11-12
 */
@ConditionalOnProperty(prefix = "ai", name = "enabled", havingValue = "true", matchIfMissing = true)
@RestController
@RequestMapping("${adminPath}/ai/agentChat")
public class AiAgentChatController extends BaseController {

	@Autowired
	private AiAgentService aiAgentService;

	@Autowired
	private AiChatService aiChatService;

	/**
	 * 对话消息列表（消息表），会话不存在或不属于当前用户时返回空列表
	 */
	@GetMapping("message")
	public List<Map<String, Object>> message(String conversationId) {
		List<Map<String, Object>> list = ListUtils.newArrayList();
		for (AiChatMessage aiChatMessage : aiChatService.findChatMessageList(conversationId)) {
			list.add(toMessageItem(aiChatMessage));
		}
		return list;
	}

	/**
	 * 对话消息列表分页（消息表），从最新一页开始，向前翻页
	 * @param conversationId 会话编号
	 * @param pageNo 从末尾往前的页码：1 表示最新一页
	 * @param pageSize 每页条数，不传则取后端配置 ai.chat.messagePageSize
	 * @return 分页数据（list 为正序消息，count 为总条数，pageNo 为从末尾往前的页码）
	 */
	@GetMapping("messagePage")
	public Page<Map<String, Object>> messagePage(String conversationId, Integer pageNo, Integer pageSize) {
		Page<AiChatMessage> page = aiChatService.findChatMessagePage(conversationId,
				pageNo == null ? 1 : pageNo,
				pageSize == null || pageSize < 1 ? AiChatService.CHAT_MESSAGE_PAGE_SIZE : pageSize);
		List<Map<String, Object>> list = ListUtils.newArrayList();
		for (AiChatMessage aiChatMessage : page.getList()) {
			list.add(toMessageItem(aiChatMessage));
		}
		return new Page<>(page.getPageNo(), page.getPageSize(), page.getCount(), list);
	}

	/**
	 * 消息转换为前端回显结构
	 * @param aiChatMessage 消息
	 */
	private Map<String, Object> toMessageItem(AiChatMessage aiChatMessage) {
		Map<String, Object> item = MapUtils.newHashMap();
		item.put("id", aiChatMessage.getId());
		// 回复的消息编号：助手消息指向对应的用户消息，前端用于问答配对、重新生成等
		item.put("parentId", aiChatMessage.getParentId());
		item.put("messageType",
				AiChatMessageService.ROLE_USER.equals(aiChatMessage.getMsgType()) ? "USER" : "ASSISTANT");
		item.put("text", aiChatMessage.getMsgText());
		item.put("createDate", aiChatMessage.getCreateDate());
		// Token 用量（元数据 JSON），前端显示输入、输出、合计、缓存命中等
		Map<String, Object> usage = aiChatService.getChatMessageUsage(aiChatMessage);
		if (usage != null) {
			item.put("usage", usage);
		}
		// 本条回复实际使用的模型编码（智能体切换模型后仍可准确定位、核算成本）
		if (StringUtils.isNotBlank(aiChatMessage.getModelCode())) {
			item.put("modelCode", aiChatMessage.getModelCode());
		}
		// 本条回复消耗的 Token 合计与金额（按调用当时的价格计算）
		if (aiChatMessage.getTotalTokens() != null) {
			item.put("totalTokens", aiChatMessage.getTotalTokens());
		}
		if (aiChatMessage.getTotalCost() != null) {
			item.put("totalCost", aiChatMessage.getTotalCost());
			// 金额币种（取自调用当时的单价快照）
			String currency = aiChatService.getChatMessageCurrency(aiChatMessage);
			if (StringUtils.isNotBlank(currency)) {
				item.put("totalCostCurrency", currency);
			}
		}
		// 深度思考内容（元数据 JSON），前端历史消息回显「深度思考」面板
		String reasoningContent = aiChatService.getChatMessageReasoningContent(aiChatMessage);
		if (StringUtils.isNotBlank(reasoningContent)) {
			item.put("reasoningContent", reasoningContent);
		}
		// 本轮提交的图片或文件（元数据 JSON），前端显示在消息气泡中
		List<Map<String, Object>> fileList = aiChatService.getChatMessageFiles(aiChatMessage);
		if (fileList != null) {
			item.put("fileList", fileList);
		}
		// 已执行的工具步骤与任务列表（元数据 JSON），前端回显工具卡片与任务进度
		List<Map<String, Object>> steps = aiChatService.getChatMessageToolSteps(aiChatMessage);
		if (steps != null) {
			item.put("steps", steps);
		}
		List<Map<String, Object>> taskList = aiChatService.getChatMessageTaskList(aiChatMessage);
		if (taskList != null) {
			item.put("taskList", taskList);
		}
		// 执行块顺序（元数据 JSON），前端按原顺序回显「思考 → 工具 → 正文」多阶段过程
		List<Map<String, Object>> segments = aiChatService.getChatMessageSegments(aiChatMessage);
		if (segments != null) {
			item.put("segments", segments);
		}
		return item;
	}

	/**
	 * 对话会话列表（会话表）
	 */
	@GetMapping("list")
	public List<AiChat> list(String agentId) {
		return aiChatService.findChatConversationList(agentId);
	}

	/**
	 * 对话会话列表分页（会话表），侧栏滚动到底部时按页追加
	 * @param aiChat 查询条件（agentId 为空则查询全部）
	 * @param pageNo 页码，从 1 开始
	 * @param pageSize 每页条数，不传则取后端配置 ai.chat.listPageSize
	 */
	@GetMapping("listPage")
	public Page<AiChat> listPage(AiChat aiChat, Integer pageNo, Integer pageSize) {
		aiChat.setPage(new Page<>(
				pageNo == null || pageNo < 1 ? 1 : pageNo,
				pageSize == null || pageSize < 1 ? AiChatService.CHAT_LIST_PAGE_SIZE : pageSize));
		return aiChatService.findChatConversationPage(aiChat);
	}

	/**
	 * 新建或更新对话会话（会话表）
	 */
	@PostMapping("save")
	public AiChat save(AiChat aiChat) {
		// 演示模式下也允许对话（会话、消息均为当前用户自己的数据）
		return aiChatService.saveChatConversation(aiChat);
	}

	/**
	 * 删除对话会话（含消息）
	 */
	@GetMapping("delete")
	public String delete(String id) {
		// 会话归属由 Service 校验，不存在或不属于当前用户时抛出异常
		aiChatService.deleteChatConversation(id);
		return renderResult(Global.TRUE, text("删除成功"), id);
	}

	/**
	 * 保存上传图片与聊天会话的关系，供后端多模态识图读取、以及切换会话时回显
	 */
	@PostMapping("file/save")
	public String fileSave(String id, String fileUploadIds, String delFileUploadIds) {
		aiChatService.saveChatFile(id, fileUploadIds, delFileUploadIds);
		return renderResult(Global.TRUE, text("保存成功"), id);
	}

	/**
	 * 可选模型列表（启用状态）
	 */
	@GetMapping("modelList")
	public List<Map<String, Object>> modelList() {
		List<Map<String, Object>> list = ListUtils.newArrayList();
		for (AiModel model : AiModelUtils.findModelList(null)) {
			Map<String, Object> item = MapUtils.newHashMap();
			item.put("modelCode", model.getModelCode());
			item.put("modelDesc", model.getModelDesc());
			item.put("modelName", model.getModelName());
			item.put("modelProvider", model.getModelProvider());
			item.put("modelType", model.getModelType());
			list.add(item);
		}
		return list;
	}

	/**
	 * 切换智能体使用的模型（保存到智能体，所有对话共用）
	 */
	@PostMapping("saveModel")
	public String saveModel(String id, String modelCode) {
		Global.assertDemoMode();
		if (StringUtils.isBlank(modelCode)) {
			throw new ServiceException("请选择模型");
		}
		AiAgent agent = aiAgentService.get(id, false);
		if (agent == null) {
			throw new ServiceException("智能体不存在：" + id);
		}
		AiModel model = AiModelUtils.getModel(modelCode);
		if (model == null) {
			throw new ServiceException("AI模型不存在：" + modelCode);
		}
		// 只更新模型列，避免整体保存时牵动工具、MCP、向量库等关联配置
		agent.setModel(model);
		aiAgentService.updateModel(agent);
		return renderResult(Global.TRUE, text("模型已切换"), modelCode);
	}

	/**
	 * 对话（流式输出），输出 OpenAI v1 Chat Completions 兼容的 SSE 分片
	 * <p>
	 * 分片结构：{@code { id, object: "chat.completion.chunk", created, model, choices: [{ index, delta, finish_reason }], usage }}，
	 * 正文增量见 {@code choices[0].delta.content}，思考增量见 {@code choices[0].delta.reasoning_content}，
	 * 尾块携带 {@code finish_reason: "stop"}，用量在随后独立的 {@code choices: []} 分片中下发，
	 * 流以 {@code data: [DONE]} 结束。
	 */
	@PostMapping(value = "completions", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public Flux<ServerSentEvent<?>> completions(String id, String agentId, String message) {
		if (StringUtils.isBlank(agentId)) {
			throw new ServiceException("请选择智能体");
		}
		if (StringUtils.isBlank(id)) {
			throw new ServiceException("请选择对话");
		}
		// 会话归属由 Service 在读取对话上下文时校验，避免通过会话编号越权读取他人对话
		AiAgent agent = aiAgentService.get(agentId, false);
		if (agent == null) {
			throw new ServiceException("智能体不存在：" + agentId);
		}
		// 本轮回复的费用：流式过程中由 Service 按模型单价算出，随用量分片下发，前端无需等历史消息
		AtomicReference<AiChatCompletion.Cost> costRef = new AtomicReference<>();
		return toSse(AiChatCompletion.streamOf(aiChatService.chatStream(agent, id, message, costRef), costRef::get));
	}

	/**
	 * 重新生成回复（流式输出），输出格式与 {@link #completions} 一致
	 * <p>
	 * 会删除该回复及其之后的对话，基于其父用户消息及之前的历史重新回答。
	 * @param id 会话编号
	 * @param agentId 智能体编号
	 * @param messageId 要重新生成的助手消息编号，为空则重新生成最后一条助手回复
	 * @param context 本轮隐藏上下文（如可填写表单的字段结构），与首次发送一致，保证输出格式不变
	 */
	@PostMapping(value = "regenerate", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public Flux<ServerSentEvent<?>> regenerate(String id, String agentId, String messageId, String context) {
		if (StringUtils.isBlank(agentId)) {
			throw new ServiceException("请选择智能体");
		}
		if (StringUtils.isBlank(id)) {
			throw new ServiceException("请选择对话");
		}
		// 会话归属由 Service 校验，避免通过会话编号删除他人消息并重新生成
		AiAgent agent = aiAgentService.get(agentId, false);
		if (agent == null) {
			throw new ServiceException("智能体不存在：" + agentId);
		}
		// 本轮回复的费用：流式过程中由 Service 按模型单价算出，随用量分片下发，前端无需等历史消息
		AtomicReference<AiChatCompletion.Cost> costRef = new AtomicReference<>();
		return toSse(AiChatCompletion.streamOf(
				aiChatService.regenerateChatStream(agent, id, messageId, context, costRef), costRef::get));
	}

	/**
	 * 包装为 SSE 事件流，并按 OpenAI v1 协议在末尾追加 {@code data: [DONE]} 结束标记
	 * <p>
	 * 流中途异常（模型连接被断开、响应超时、工具执行异常等）时响应头已提交，无法再改 HTTP 状态码，
	 * 这里改为在流内下发一条 {@code type: "error"} 分片，保证前端能拿到原因并正常收尾，
	 * 避免出现「没有 finish_reason、也没有 [DONE]」的无解释截断。
	 * @param chunks OpenAI 兼容的流式分片
	 * @author ThinkGem
	 */
	private Flux<ServerSentEvent<?>> toSse(Flux<AiChatCompletion> chunks) {
		// 流中途异常（模型连接被断开、响应超时、工具执行异常等）时响应头已提交，无法再改 HTTP 状态码，
		// 这里在转成 SSE 之前就地补一条 type: "error" 分片，保证前端能拿到原因并正常收尾。
		// 注意：兜底必须放在 AiChatCompletion 这一层。ServerSentEvent<?> 的通配符在链式调用中
		// 会产生不同的捕获变量（capture of ?），map 的类型参数无法统一，编译会报「不兼容的上限」
		Flux<AiChatCompletion> body = chunks.onErrorResume(e -> {
			String errorMessage = getStreamErrorMessage(e);
			logger.error("AI 流式响应中断：{}", errorMessage, e);
			return Flux.just(AiChatCompletion.ofError(errorMessage));
		});
		Flux<ServerSentEvent<?>> events = body
				.map(chunk -> (ServerSentEvent<?>) ServerSentEvent.builder(chunk).build());
		// 结束标记为字符串类型，先按通配类型持有，避免 concatWith 泛型下限冲突
		ServerSentEvent<?> done = ServerSentEvent.builder("[DONE]").build();
		return events.concatWith(Flux.just(done));
	}

	/**
	 * 流式响应中断的错误信息：业务异常直接用其提示，其它异常统一给出可读文案并附原始原因
	 * @param e 中断原因
	 */
	private String getStreamErrorMessage(Throwable e) {
		if (e instanceof ServiceException) {
			return StringUtils.defaultIfBlank(e.getMessage(), text("响应异常"));
		}
		String message = e == null ? null : e.getMessage();
		if (StringUtils.isBlank(message)) {
			return text("响应异常，请稍后重试");
		}
		// 精简常见的技术前缀，前端展示更易读
		return text("响应异常") + "：" + message;
	}

}
