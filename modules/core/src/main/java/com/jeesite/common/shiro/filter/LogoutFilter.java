/**
 * Copyright (c) 2013-Now https://jeesite.com All rights reserved.
 * No deletion without permission, or be held responsible to law.
 */
package com.jeesite.common.shiro.filter;

import com.jeesite.common.config.Global;
import com.jeesite.common.lang.StringUtils;
import com.jeesite.common.shiro.realm.BaseAuthorizingRealm;
import com.jeesite.common.shiro.realm.LoginInfo;
import com.jeesite.common.web.http.ServletUtils;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.shiro.session.SessionException;
import org.apache.shiro.subject.Subject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 登出过滤器
 * @author ThinkGem
 * @version 2026-12-07
 */
public class LogoutFilter extends org.apache.shiro.web.filter.authc.LogoutFilter {
	
	private static final Logger logger = LoggerFactory.getLogger(LogoutFilter.class);
	private BaseAuthorizingRealm authorizingRealm; // 安全认证类
	
	@Override
	protected boolean preHandle(ServletRequest request, ServletResponse response) throws Exception {
		try{
			Subject subject = getSubject(request, response);
			String logoutUrl = getLogoutUrl();
			// 退出地址指向 /oauth2/logout 开头的处理地址时，由该地址自行销毁本地会话（支持 OIDC 双向退出）
			boolean isOidcLogout = StringUtils.startsWith(logoutUrl, "/oauth2/logout");
	        //try/catch added for SHIRO-298:
	        try {
	        	Object principal = subject.getPrincipal();
	        	if (principal != null){
	        		LoginInfo loginInfo = (LoginInfo)principal;
	        		
	        		// 退出成功之前调用退出事件，方便记录日志等相关销毁工作
	        		authorizingRealm.onLogoutSuccess(loginInfo, (HttpServletRequest)request);
	        		
	        		// 设定了用户类型的登录页面，则退出到对应用户类型的登录页面
		        	String userType = loginInfo.getParam("userType");
	        		if(StringUtils.isNotBlank(userType)){
	        			logoutUrl += StringUtils.contains(logoutUrl, "?") ? "&" : "?";
	        			logoutUrl += "param_userType=" + userType;
	        		}
	        	}
				// 退出登录（oauth2 由目标地址自己处理 logout）
				if (!isOidcLogout) {
					subject.logout();
				}
	        } catch (SessionException ise) {
	            logger.debug("Encountered session exception during logout.  This can generally safely be ignored.", ise);
	        }
	        
			// 如果是Ajax请求，且配置了转发地址，则在本地会话销毁前转发到该地址处理（如：注销统一认证服务端会话）
			if (ServletUtils.isAjaxRequest((HttpServletRequest) request)) {
				try {
					request.getRequestDispatcher(logoutUrl).forward(request, response);
				} catch (Exception e) {
					logger.warn("Ajax 退出请求转发失败，降级为本地退出：{}", e.getMessage());
				}
			} else {
				issueRedirect(request, response, logoutUrl);
			}
			return false;
		}catch(Exception e){
			logger.debug("Encountered session exception during logout.  This can generally safely be ignored.", e);
		}
		return false;
	}
	
	/**
	 * 登出跳转URL
	 */
	protected String getLogoutUrl() {
		String url = Global.getProperty("shiro.logoutUrl");
		// 如果配置了登出之后跳转的url，并且url不能为 ${adminPath}/logout 否则会造成死循环。
		if (StringUtils.isNotBlank(url) && !url.equals((Global.getAdminPath()+"/logout"))){
			return url;
		}
		return getRedirectUrl();
	}

	public void setAuthorizingRealm(BaseAuthorizingRealm authorizingRealm) {
		this.authorizingRealm = authorizingRealm;
	}
	
}
