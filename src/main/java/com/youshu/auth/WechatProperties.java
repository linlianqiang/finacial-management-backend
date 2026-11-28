package com.youshu.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("youshu.wechat")
public record WechatProperties(String appId, String appSecret) {}
