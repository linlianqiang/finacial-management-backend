package com.youshu.auth;

import com.youshu.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import com.youshu.finance.FinanceService;
import com.youshu.finance.FinanceModels.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class AuthService {
    private final JdbcTemplate jdbc;
    private final FinanceService finance;
    private final WechatClient wechat;
    private final WechatProperties wechatProperties;
    private final AuthProperties properties;
    private final SecureRandom random = new SecureRandom();

    public AuthService(JdbcTemplate jdbc, WechatClient wechat, WechatProperties wechatProperties, AuthProperties properties, FinanceService finance) {
        this.finance = finance;
        this.jdbc = jdbc;
        this.wechat = wechat;
        this.wechatProperties = wechatProperties;
        this.properties = properties;
    }

    @Transactional
    public LoginResult login(String code) {
        String openId = wechat.exchange(code);
        // Serialize first-login initialization using the existing finance mutation lock.
        jdbc.queryForObject("SELECT id FROM finance_lock WHERE id=1 FOR UPDATE", Integer.class);
        var users = findUser(openId);
        if (users.isEmpty()) {
            String userId = UUID.randomUUID().toString();
            jdbc.update("INSERT INTO app_user(id, app_id, open_id, nickname, created_at) VALUES (?, ?, ?, ?, ?)",
                    userId, wechatProperties.appId(), openId, "微信用户", OffsetDateTime.now(ZoneOffset.UTC));
            var book = finance.createBook(userId, new BookRequest("生活开支账本", BookKind.PERSONAL));
            jdbc.update("INSERT INTO user_preference(user_id,default_book_id,theme) VALUES (?,?,'LIGHT')",
                    userId, book.get("id"));
            users = findUser(openId);
        }
        UserView user = users.get(0);
        finance.ensureDefaultAccounts(user.id());
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = Instant.now().plus(properties.tokenTtl());
        jdbc.update("INSERT INTO auth_session(token_hash, user_id, expires_at) VALUES (?, ?, ?)",
                hash(token), user.id(), expiresAt.atOffset(ZoneOffset.UTC));
        return new LoginResult(token, "Bearer", properties.tokenTtl().toSeconds(), expiresAt, user);
    }

    private java.util.List<UserView> findUser(String openId) {
        return jdbc.query("SELECT id, nickname FROM app_user WHERE app_id = ? AND open_id = ?",
                (rs, row) -> new UserView(rs.getString("id"), rs.getString("nickname")), wechatProperties.appId(), openId);
    }

    public Session authenticate(String authorization) {
        if (authorization == null || !authorization.matches("(?i)Bearer [A-Za-z0-9_-]{43}")) throw unauthorized();
        String tokenHash = hash(authorization.substring(7));
        var sessions = jdbc.query("""
                SELECT u.id, u.nickname FROM auth_session s JOIN app_user u ON s.user_id = u.id
                WHERE s.token_hash = ? AND s.expires_at > ?
                """, (rs, row) -> new Session(tokenHash, new UserView(rs.getString("id"), rs.getString("nickname"))),
                tokenHash, OffsetDateTime.now(ZoneOffset.UTC));
        if (sessions.isEmpty()) throw unauthorized();
        return sessions.get(0);
    }

    public void logout(Session session) {
        jdbc.update("DELETE FROM auth_session WHERE token_hash = ?", session.tokenHash());
    }

    @Scheduled(fixedDelay = 3600000, initialDelay = 3600000)
    public void cleanupExpiredSessions() {
        jdbc.update("DELETE FROM auth_session WHERE expires_at <= ?", OffsetDateTime.now(ZoneOffset.UTC));
    }

    private ApiException unauthorized() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "未登录或登录已失效");
    }

    private String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public record UserView(String id, String nickname) {}
    public record Session(String tokenHash, UserView user) {}
    public record LoginResult(String accessToken, String tokenType, long expiresIn, Instant expiresAt, UserView user) {}
}
