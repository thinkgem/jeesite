/**
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 */
package com.jeesite.modules.ai.entity;

import jakarta.validation.constraints.Size;
import com.jeesite.common.entity.BaseEntity;

import com.jeesite.common.entity.DataEntity;
import com.jeesite.common.mybatis.annotation.Column;
import com.jeesite.common.mybatis.annotation.Table;
import com.jeesite.common.mybatis.mapper.query.QueryType;

import java.io.Serial;

/**
 * AI聊天对话 Entity
 * @author ThinkGem
 * @version 2026-11-12
 */
@Table(name = "${_prefix}ai_chat", alias = "a", label = "AI聊天对话", columns = {
		@Column(name = "id", attrName = "id", label = "编号", isPK = true),
		@Column(name = "agent_id", attrName = "agentId", label = "智能体编码"),
		@Column(name = "chat_title", attrName = "chatTitle", label = "对话标题", queryType = QueryType.LIKE),
		@Column(name = "chat_type", attrName = "chatType", label = "对话类型", comment = "对话类型（text、image）"),
		@Column(name = "weight", attrName = "weight", label = "权重", isUpdateForce = true),
		@Column(includeEntity = DataEntity.class),
		@Column(includeEntity = BaseEntity.class),
	}, orderBy = "a.weight DESC, a.update_date DESC"
)
public class AiChat extends DataEntity<AiChat> {
	
	@Serial
	private static final long serialVersionUID = 1L;
	protected String agentId;		// 智能体编码
	protected String chatTitle;		// 对话标题
	protected String chatType;		// 对话类型（text、image）
	protected Integer weight;		// 权重

	public AiChat() {
		this(null);
	}
	
	public AiChat(String id){
		super(id);
	}
	
	@Size(min=0, max=64, message="智能体编码长度不能超过 64 个字符")
	public String getAgentId() {
		return agentId;
	}

	public void setAgentId(String agentId) {
		this.agentId = agentId;
	}
	
	@Size(min=0, max=100, message="对话标题长度不能超过 100 个字符")
	public String getChatTitle() {
		return chatTitle;
	}

	public void setChatTitle(String chatTitle) {
		this.chatTitle = chatTitle;
	}
	
	@Size(min=0, max=32, message="对话类型长度不能超过 32 个字符")
	public String getChatType() {
		return chatType;
	}

	public void setChatType(String chatType) {
		this.chatType = chatType;
	}
	
	public Integer getWeight() {
		return weight;
	}

	public void setWeight(Integer weight) {
		this.weight = weight;
	}
	
}