package com.youshu.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.youshu.common.ApiException;
import java.time.Duration;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.MediaType;
import java.util.List;

@Component
public class WechatClient {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(WechatClient.class);
    private final WechatProperties properties;
    private final RestClient client;

    @Autowired
    public WechatClient(WechatProperties properties, RestClient.Builder builder) {
        this(properties, configure(builder).build());
    }

    WechatClient(WechatProperties properties, RestClient client) {
        this.properties = properties;
        this.client = client;
    }

    static RestClient.Builder configure(RestClient.Builder builder) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        var json = new MappingJackson2HttpMessageConverter();
        json.setSupportedMediaTypes(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_PLAIN));
        return builder.requestFactory(factory).baseUrl("https://api.weixin.qq.com")
                .messageConverters(converters -> converters.add(0, json));
    }

    public String exchange(String code) {
        long started = System.nanoTime();
        LOG.info("Wechat session exchange started");
        if (!StringUtils.hasText(properties.appId()) || !StringUtils.hasText(properties.appSecret())) {
            LOG.error("Wechat credentials missing");
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "WECHAT_NOT_CONFIGURED", "请配置微信小程序 AppID 和 AppSecret");
        }
        SessionResponse response;
        try {
            response = client.get().uri(builder -> builder.path("/sns/jscode2session")
                    .queryParam("appid", "{appid}").queryParam("secret", "{secret}")
                    .queryParam("js_code", "{code}").queryParam("grant_type", "authorization_code")
                    .build(properties.appId(), properties.appSecret(), code))
                    .retrieve().body(SessionResponse.class);
        } catch (RestClientException ex) {
            Throwable cause = ex;
            for (int i = 0; i < 10 && cause.getCause() != null && cause.getCause() != cause; i++) cause = cause.getCause();
            // Exception messages and response bodies can contain credentials or login codes.
            LOG.error("Wechat request failed: type={}, causeType={}, httpStatus={}, elapsedMs={}",
                    ex.getClass().getSimpleName(), cause.getClass().getSimpleName(),
                    ex instanceof org.springframework.web.client.RestClientResponseException responseError
                            ? responseError.getStatusCode().value() : null,
                    (System.nanoTime() - started) / 1_000_000);
            throw unavailable();
        }
        if (response == null) {
            LOG.error("Wechat returned empty response");
            throw unavailable();
        }
        if (response.errcode() != null && response.errcode() != 0) {
            LOG.warn("Wechat rejected session exchange: errcode={}, elapsedMs={}", response.errcode(),
                    (System.nanoTime() - started) / 1_000_000);
            if (response.errcode() == 40029 || response.errcode() == 40163 || response.errcode() == 40226) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "WECHAT_CODE_INVALID", "微信登录失败，请重新调用 wx.login 获取 code");
            }
            if (response.errcode() == 45011) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "WECHAT_RATE_LIMITED", "登录过于频繁，请稍后重试");
            }
            throw unavailable();
        }
        if (!StringUtils.hasText(response.openid())) {
            LOG.error("Wechat response missing openid");
            throw unavailable();
        }
        LOG.info("Wechat session exchange succeeded: elapsedMs={}", (System.nanoTime() - started) / 1_000_000);
        return response.openid();
    }

    private ApiException unavailable() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "WECHAT_UNAVAILABLE", "微信登录服务暂时不可用，请稍后重试");
    }

    // session_key 不落库，也不向客户端返回。
    @JsonIgnoreProperties(ignoreUnknown = true)
    record SessionResponse(@JsonProperty("openid") String openid, Integer errcode) {}
}
