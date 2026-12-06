/**
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 */
package com.jeesite.modules.sys.web;

import com.jeesite.common.config.Global;
import com.jeesite.common.entity.Page;
import com.jeesite.common.lang.StringUtils;
import com.jeesite.common.service.ServiceException;
import com.jeesite.common.web.BaseController;
import com.jeesite.modules.sys.entity.Config;
import com.jeesite.modules.sys.service.ConfigService;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.shiro.authz.annotation.RequiresPermissions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.List;


/**
 * 参数设置 Controller
 * @author ThinkGem
 * @version 2019-07-31
 */
@Controller
@RequestMapping(value = "${adminPath}/sys/config")
@ConditionalOnProperty(name={"config.enabled","web.core.enabled"}, havingValue="true", matchIfMissing=true)
@Hidden
public class ConfigController extends BaseController {

	private final ConfigService configService;

	public ConfigController(ConfigService configService) {
		this.configService = configService;
	}

	/**
	 * 获取数据
	 */
	@ModelAttribute
	public Config get(String id, boolean isNewRecord) {
		return configService.get(id, isNewRecord);
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("sys:config:view")
	@RequestMapping(value = "list")
	public String list(Config config, Model model) {
		model.addAttribute("config", config);
		return "modules/sys/configList";
	}
	
	/**
	 * 查询列表
	 */
	@RequiresPermissions("sys:config:view")
	@RequestMapping(value = "listData")
	@ResponseBody
	public Page<Config> listData(Config config, HttpServletRequest request, HttpServletResponse response) {
		config.setPage(new Page<>(request, response));
		Page<Config> page = configService.findPage(config); 
		return page;
	}

	/**
	 * 获取全部参数（界面化配置使用）
	 */
	@RequiresPermissions("sys:config:view")
	@RequestMapping(value = "all")
	@ResponseBody
	public List<Config> all() {
		return configService.findList(new Config());
	}

	/**
	 * 查看编辑表单
	 */
	@RequiresPermissions("sys:config:view")
	@RequestMapping(value = "form")
	public String form(Config config, Model model) {
		model.addAttribute("config", config);
		return "modules/sys/configForm";
	}
	
	/**
	 * 保存数据
	 */
	@RequiresPermissions("sys:config:edit")
	@PostMapping(value = "save")
	@ResponseBody
	public String save(@Validated Config config, HttpServletRequest request) {
		// 获取原数据的isSys状态，如果是系统数据，则必须超级管理员编辑
		Config old = super.getWebDataBinderSource(request);
		if (old != null && Global.YES.equals(old.getIsSys()) && !config.currentUser().isSuperAdmin()){
			return renderResult(Global.FALSE, text("越权操作，只有超级管理员才能修改系统数据！"));
		}
		// 不是超级管理员，不能修改Name和Key
		if (old != null && !config.currentUser().isSuperAdmin()){
			config.setConfigName(old.getConfigName());
			config.setConfigKey(old.getConfigKey());
			config.setIsSys(Global.NO);
		}
		configService.save(config);
		return renderResult(Global.TRUE, text("保存参数成功"));
	}
	
	/**
	 * 保存界面化配置（仅保存有变更的项）
	 */
	@RequiresPermissions("sys:config:edit")
	@PostMapping(value = "saveValues")
	@ResponseBody
	@Transactional(rollbackFor = Exception.class)
	public String saveValues(@RequestBody List<Config> configList) {
		if (configList == null || configList.isEmpty()) {
			return renderResult(Global.TRUE, text("没有需要保存的参数"));
		}
		for (Config item : configList) {
			Config where = new Config();
			where.setConfigKey(item.getConfigKey());
			List<Config> oldList = configService.findList(where);
			// 参数键不存在时自动创建，参数名称默认取界面标题，可在参数管理中修改
			if (oldList.isEmpty()) {
				Config config = new Config();
				config.setConfigName(StringUtils.defaultIfBlank(item.getConfigName(), item.getConfigKey()));
				config.setConfigKey(item.getConfigKey());
				config.setConfigValue(item.getConfigValue());
				config.setIsSys(Global.NO);
				config.setStatus(Config.STATUS_NORMAL);
				configService.save(config);
				continue;
			}
			Config old = oldList.get(0);
			// 值未变化，直接跳过，不产生 update
			if (StringUtils.equals(old.getConfigValue(), item.getConfigValue())) {
				continue;
			}
			// 系统内置参数，必须超级管理员编辑
			if (Global.YES.equals(old.getIsSys()) && !old.currentUser().isSuperAdmin()) {
				throw new ServiceException(text("越权操作，只有超级管理员才能修改系统数据！"));
			}
			old.setConfigValue(item.getConfigValue());
			configService.save(old);
		}
		return renderResult(Global.TRUE, text("保存参数成功"));
	}

	/**
	 * 验证Key是否有效
	 */
	@RequiresPermissions("sys:config:edit")
	@RequestMapping(value = "checkConfigKey")
	@ResponseBody
	public String checkConfigKey(String oldConfigKey, String configKey) {
		Config where = new Config();
		where.setConfigKey(configKey);
		if (configKey != null && configKey.equals(oldConfigKey)) {
			return Global.TRUE;
		} else if (configKey != null && configService.findCount(where) == 0) {
			return Global.TRUE;
		}
		return Global.FALSE;
	}
	
	/**
	 * 删除数据
	 */
	@RequiresPermissions("sys:config:edit")
	@RequestMapping(value = "delete")
	@ResponseBody
	public String delete(Config config, HttpServletRequest request) {
		if (StringUtils.isNotBlank(request.getParameter("isSys"))){
			return renderResult(Global.FALSE, text("越权操作，isSys非法参数"));
		}
		// 获取原数据的isSys状态，如果是系统数据，则必须超级管理员编辑
		Config old = super.getWebDataBinderSource(request);
		if (old != null && Global.YES.equals(old.getIsSys()) && !config.currentUser().isSuperAdmin()){
			return renderResult(Global.FALSE, text("越权操作，只有超级管理员才能修改系统数据！"));
		}
		configService.delete(config);
		return renderResult(Global.TRUE, text("删除参数成功"));
	}

}