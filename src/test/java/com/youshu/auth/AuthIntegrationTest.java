package com.youshu.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.sql.init.schema-locations=classpath:schema-h2.sql", "spring.datasource.username=sa", "spring.datasource.url=jdbc:h2:mem:auth-test;DB_CLOSE_DELAY=-1", "youshu.wechat.app-id=test-app"})
@AutoConfigureMockMvc
class AuthIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean WechatClient wechat;

    @BeforeEach
    void setup() {
        jdbc.update("DELETE FROM auth_session");
        jdbc.update("DELETE FROM user_preference");
        jdbc.update("DELETE FROM finance_audit");
        jdbc.update("DELETE FROM book_member");
        jdbc.update("DELETE FROM ledger_book");
        jdbc.update("DELETE FROM user_category");
        jdbc.update("DELETE FROM ledger_account");
        jdbc.update("DELETE FROM app_user");
        when(wechat.exchange(anyString())).thenReturn("server-verified-openid");
    }

    @Test
    void deploymentHealthIsAvailableWithoutAuthentication() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    private JsonNode login() throws Exception {
        String body = mvc.perform(post("/api/auth/wechat/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"fresh-code\"}"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.openid").doesNotExist())
                .andExpect(jsonPath("$.data.session_key").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(body).get("data");
    }

    @Test
    void loginReuseUserAndLogoutOnlyCurrentSession() throws Exception {
        JsonNode first = login();
        JsonNode second = login();
        assertThat(first.get("user").get("id")).isEqualTo(second.get("user").get("id"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM app_user", Integer.class)).isEqualTo(1);
        String userId = first.get("user").get("id").asText();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ledger_book WHERE owner_id=?", Integer.class, userId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT name FROM ledger_book WHERE owner_id=?", String.class, userId)).isEqualTo("生活开支账本");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_preference p JOIN book_member m ON p.default_book_id=m.book_id AND p.user_id=m.user_id WHERE p.user_id=? AND m.role='OWNER'", Integer.class, userId)).isEqualTo(1);
        String token = first.get("accessToken").asText();
        assertThat(jdbc.queryForList("SELECT token_hash FROM auth_session", String.class)).doesNotContain(token);
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(first.get("user").get("id").asText()));
        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + second.get("accessToken").asText())).andExpect(status().isOk());
    }

    @Test
    void expiredAndMissingAndForgedTokensAreRejected() throws Exception {
        String token = login().get("accessToken").asText();
        jdbc.update("UPDATE auth_session SET expires_at = ?", java.time.OffsetDateTime.now().minusDays(1));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + "a".repeat(43))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/logout")).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsInvalidBodyAndClientSuppliedIdentity() throws Exception {
        for (String body : new String[]{"{}", "{\"code\":\" \"}", "{", "{\"code\":\"x\",\"openid\":\"forged\"}", "{\"code\":\"" + "a".repeat(257) + "\"}"}) {
            mvc.perform(post("/api/auth/wechat/login").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        verifyNoInteractions(wechat);
    }

    @Test
    void failedWechatLoginDoesNotCreateUserOrSession() throws Exception {
        when(wechat.exchange(anyString())).thenThrow(new com.youshu.common.ApiException(
                org.springframework.http.HttpStatus.UNAUTHORIZED, "WECHAT_CODE_INVALID", "微信登录失败"));
        mvc.perform(post("/api/auth/wechat/login").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"used\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("WECHAT_CODE_INVALID"));
        verify(wechat).exchange("used");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM app_user", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM auth_session", Integer.class)).isZero();
    }
}
