/**
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 */
package com.jeesite.modules.ai.cms.service;

import com.jeesite.common.cache.CacheUtils;
import com.jeesite.common.collect.ListUtils;
import com.jeesite.common.collect.MapUtils;
import com.jeesite.common.idgen.IdGen;
import com.jeesite.common.lang.DateUtils;
import com.jeesite.common.lang.StringUtils;
import com.jeesite.modules.ai.cms.entity.AiChatCompletion;
import com.jeesite.modules.ai.cms.utils.AiThinkUtils;
import com.jeesite.modules.sys.utils.UserUtils;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.session.EventFilter;
import org.springframework.ai.session.Session;
import org.springframework.ai.session.SessionEvent;
import org.springframework.ai.session.SessionRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AI 对话会话存储（基于 JeeSite 缓存）
 * @author ThinkGem
 */
@Service
public class CacheSessionRepository implements SessionRepository {

	private static final String CMS_CHAT_MSG_CACHE = "cmsChatMsgCache";

	private static final Object LOCK = new Object();

	/**
	 * 消息时间，存放在 Message 的 metadata 中，随消息一起返回给前端
	 */
	public static final String MESSAGE_CREATE_DATE = "createDate";

	/**
	 * Token 用量统计，存放在 Message 的 metadata 中，随消息一起返回给前端
	 */
	public static final String MESSAGE_USAGE = "usage";

	/**
	 * 构建用户维度的复合缓存键。
	 * Spring AI 在异步线程中执行消息，必须在请求线程上调用
	 */
	public static String genUserConversationId() {
		String userCode = UserUtils.getUser().getId();
		return userCode + ":" + IdGen.nextId();
	}

	/**
	 * 检查用户维度的复合缓存键权限。
	 * 返回 true 表示「有权限」，即该会话属于当前登录用户。
	 * 会话 ID 的格式为：用户编码 + ":" + 雪花 ID（见 {@link #genUserConversationId()}）。
	 * 未登录时会话 ID 必然不匹配，无需额外判空。
	 */
	public static boolean checkPermiByConversationId(String conversationId) {
		String userCode = UserUtils.getUser().getId();
		return StringUtils.startsWith(conversationId, userCode + ":");
	}

	/**
	 * 获取会话的对话消息（活跃视图，最近 1024 条事件）
	 * @param conversationId 会话 ID
	 * @return 消息列表
	 */
	public List<Message> getChatMessages(String conversationId) {
		EventFilter filter = EventFilter.active().toBuilder().lastN(1024).build();
		return findEvents(conversationId, filter).stream().map(SessionEvent::getMessage).toList();
	}

	@Override
	public Session save(Session session) {
		synchronized (LOCK) {
			SessionData data = getSessionData(session.id());
			Session saved = data == null ? session : Session.builder()
					.id(session.id())
					.createdAt(data.session().createdAt())
					.expiresAt(session.expiresAt())
					.metadata(session.metadata())
					.build();
			CacheUtils.put(CMS_CHAT_MSG_CACHE, session.id(), data == null
					? new SessionData(saved, List.of(), 0L)
					: new SessionData(saved, data.events(), data.version()));
			return saved;
		}
	}

	@Override
	public boolean saveIfAbsent(Session session) {
		synchronized (LOCK) {
			if (getSessionData(session.id()) != null) {
				return false;
			}
			CacheUtils.put(CMS_CHAT_MSG_CACHE, session.id(), new SessionData(session, List.of(), 0L));
			return true;
		}
	}

	@Override
	public Session findById(String sessionId) {
		SessionData data = getSessionData(sessionId);
		return data == null ? null : data.session();
	}

	@Override
	public List<Session> findByMetadata(String name, String value) {
		return CacheUtils.getCache(CMS_CHAT_MSG_CACHE).keys().stream()
				.map(Object::toString)
				.map(CacheSessionRepository::getSessionData)
				.filter(data -> data != null && data.session().metadata().containsKey(name)
						&& value.equals(String.valueOf(data.session().metadata().get(name))))
				.map(SessionData::session)
				.sorted(Comparator.comparing(Session::createdAt).thenComparing(Session::id))
				.toList();
	}

	@Override
	public void delete(String sessionId) {
		CacheUtils.remove(CMS_CHAT_MSG_CACHE, sessionId);
	}

	@Override
	public int deleteExpiredSessions(Instant before) {
		int[] deleted = {0};
		for (String sessionId : CacheUtils.getCache(CMS_CHAT_MSG_CACHE).keys().stream().map(Object::toString).toList()) {
			synchronized (LOCK) {
				SessionData data = getSessionData(sessionId);
				if (data != null && data.session().expiresAt() != null && data.session().expiresAt().isBefore(before)) {
					CacheUtils.remove(CMS_CHAT_MSG_CACHE, sessionId);
					deleted[0]++;
				}
			}
		}
		return deleted[0];
	}

	@Override
	public void appendEvent(SessionEvent event) {
		synchronized (LOCK) {
			SessionData data = getSessionData(event.getSessionId());
			if (data == null) {
				throw new IllegalArgumentException("Session not found: " + event.getSessionId());
			}
			if (data.events().stream().anyMatch(e -> e.getId().equals(event.getId()))) {
				return;
			}
			List<SessionEvent> events = ListUtils.newArrayList(data.events());
			events.add(fillCreateDate(event));
			CacheUtils.put(CMS_CHAT_MSG_CACHE, event.getSessionId(), data.withEvents(events));
		}
	}

	@Override
	public boolean appendEvents(String sessionId, List<SessionEvent> events, long expectedVersion) {
		synchronized (LOCK) {
			SessionData data = getSessionData(sessionId);
			if (data == null) {
				throw new IllegalArgumentException("Session not found: " + sessionId);
			}
			if (data.version() != expectedVersion) {
				return false;
			}
			Set<String> ids = new HashSet<>();
			data.events().forEach(e -> ids.add(e.getId()));
			for (SessionEvent event : events) {
				if (!sessionId.equals(event.getSessionId()) || !ids.add(event.getId())) {
					throw new IllegalArgumentException("Invalid event: " + event.getId());
				}
			}
			List<SessionEvent> newEvents = ListUtils.newArrayList(data.events());
			events.forEach(e -> newEvents.add(fillCreateDate(e)));
			CacheUtils.put(CMS_CHAT_MSG_CACHE, sessionId, data.withEvents(newEvents));
			return true;
		}
	}

	@Override
	public long getEventVersion(String sessionId) {
		SessionData data = getSessionData(sessionId);
		return data == null ? 0L : data.version();
	}

	@Override
	public List<SessionEvent> findEvents(String sessionId, EventFilter filter) {
		SessionData data = getSessionData(sessionId);
		return data == null ? List.of() : filter.apply(data.events());
	}

	/**
	 * 为会话最后一条助手消息回填深度思考内容与 Token 用量统计。
	 * <p>
	 * Spring AI 的 ChatClientMessageAggregator 对消息 metadata 采用 last-wins 合并，
	 * 而 Ollama 等模型的思考字段是逐分片增量下发的，聚合后仅剩最后一个分片的一小段
	 * （非空但不完整），因此不能在已存在时跳过；这里始终用流输出过程中累积的
	 * 完整思考内容覆盖，保证历史消息可以回显「深度思考」。
	 * <p>
	 * Token 用量由模型随流式最后一条分片返回，SessionMemoryAdvisor 写入会话时并不携带，
	 * 这里一并回填到 metadata 中，保证历史消息可以回显用量统计。
	 * @param conversationId 会话 ID
	 * @param reasoningContent 完整的思考内容（为空则不写入，但仍会清理原生思考字段）
	 * @param usage Token 用量统计（为空则不写入）
	 * @author ThinkGem
	 */
	public void fillLastAssistantMetadata(String conversationId, String reasoningContent,
			AiChatCompletion.Usage usage) {
		if (StringUtils.isBlank(conversationId)
				|| (StringUtils.isBlank(reasoningContent) && usage == null)) {
			return;
		}
		synchronized (LOCK) {
			SessionData data = getSessionData(conversationId);
			if (data == null) {
				return;
			}
			int index = -1;
			for (int i = data.events().size() - 1; i >= 0; i--) {
				SessionEvent event = data.events().get(i);
				if (event.hasMessage() && event.getMessageType() == MessageType.ASSISTANT) {
					index = i;
					break;
				}
			}
			if (index < 0) {
				return;
			}
			SessionEvent event = data.events().get(index);
			Message message = event.getMessage();
			Map<String, Object> newMetadata = AiThinkUtils.cleanMetadata(message.getMetadata(), reasoningContent);
			if (usage != null) {
				newMetadata.put(MESSAGE_USAGE, usage);
			}
			Message newMessage = ((AssistantMessage) message).mutate().properties(newMetadata).build();
			SessionEvent newEvent = SessionEvent.builder()
					.id(event.getId())
					.sessionId(event.getSessionId())
					.timestamp(event.getTimestamp())
					.type(event.getType())
					.message(newMessage)
					.payload(event.getPayload())
					.metadata(event.getMetadata())
					.build();
			List<SessionEvent> events = ListUtils.newArrayList(data.events());
			events.set(index, newEvent);
			CacheUtils.put(CMS_CHAT_MSG_CACHE, conversationId, data.withEvents(events));
		}
	}

	private static SessionData getSessionData(String sessionId) {
		return (SessionData) CacheUtils.getCache(CMS_CHAT_MSG_CACHE).get(sessionId);
	}

	/**
	 * 为消息补充发送时间，已存在的不再覆盖，保证刷新页面后时间保持不变
	 * @author ThinkGem
	 */
	private static SessionEvent fillCreateDate(SessionEvent event) {
		if (!event.hasMessage()) {
			return event;
		}
		Message message = fillCreateDate(event.getMessage());
		if (message == event.getMessage()) {
			return event;
		}
		return SessionEvent.builder()
				.id(event.getId())
				.sessionId(event.getSessionId())
				.timestamp(event.getTimestamp())
				.type(event.getType())
				.message(message)
				.payload(event.getPayload())
				.metadata(event.getMetadata())
				.build();
	}

	private static Message fillCreateDate(Message message) {
		Map<String, Object> metadata = message.getMetadata();
		if (metadata != null && metadata.get(MESSAGE_CREATE_DATE) != null) {
			return message;
		}
		Map<String, Object> newMetadata = metadata == null ? MapUtils.newHashMap() : MapUtils.newHashMap(metadata);
		newMetadata.put(MESSAGE_CREATE_DATE, DateUtils.formatDateTime(new Date()));
		return switch (message.getMessageType()) {
			case USER -> ((UserMessage) message).mutate().metadata(newMetadata).build();
			case ASSISTANT -> ((AssistantMessage) message).mutate().properties(newMetadata).build();
			default -> message;
		};
	}

	private record SessionData(Session session, List<SessionEvent> events, long version) {
		SessionData withEvents(List<SessionEvent> newEvents) {
			return new SessionData(this.session, newEvents, this.version + 1);
		}
	}

}
