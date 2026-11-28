package com.youshu.auth;

import com.youshu.common.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class WechatClientTest {
    MockRestServiceServer server;
    WechatClient client;

    @BeforeEach
    void setup() {
        RestClient.Builder builder = WechatClient.configure(RestClient.builder());
        server = MockRestServiceServer.bindTo(builder).build();
        client = new WechatClient(new WechatProperties("app", "secret"), builder.build());
    }

    @Test
    void exchangesCodeAndAcceptsWechatTextResponse() {
        server.expect(requestTo("https://api.weixin.qq.com/sns/jscode2session?appid=app&secret=secret&js_code=fresh&grant_type=authorization_code"))
                .andRespond(withSuccess("{\"openid\":\"verified\",\"session_key\":\"private\"}", MediaType.TEXT_PLAIN));
        assertThat(client.exchange("fresh")).isEqualTo("verified");
        server.verify();
    }

    @Test
    void invalidCodeIsRejected() {
        server.expect(anything()).andRespond(withSuccess("{\"errcode\":40029,\"errmsg\":\"invalid code\"}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.exchange("bad")).isInstanceOfSatisfying(ApiException.class,
                ex -> assertThat(ex.code()).isEqualTo("WECHAT_CODE_INVALID"));
    }

    @Test
    void upstreamFailureIsSanitized() {
        server.expect(anything()).andRespond(withServerError());
        assertThatThrownBy(() -> client.exchange("private-code")).isInstanceOfSatisfying(ApiException.class,
                ex -> {
                    assertThat(ex.code()).isEqualTo("WECHAT_UNAVAILABLE");
                    assertThat(ex.getMessage()).doesNotContain("secret", "private-code");
                });
    }

    @Test
    void missingOpenIdIsRejected() {
        server.expect(anything()).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.exchange("code")).isInstanceOf(ApiException.class);
    }

    @Test
    void rateLimitIsMapped() {
        server.expect(anything()).andRespond(withSuccess("{\"errcode\":45011}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.exchange("code")).isInstanceOfSatisfying(ApiException.class,
                ex -> assertThat(ex.status().value()).isEqualTo(429));
    }

    @Test
    void missingCredentialsFailClosed() {
        var missing = new WechatClient(new WechatProperties("", ""), RestClient.builder());
        assertThatThrownBy(() -> missing.exchange("code")).isInstanceOfSatisfying(ApiException.class,
                ex -> assertThat(ex.code()).isEqualTo("WECHAT_NOT_CONFIGURED"));
    }
}
