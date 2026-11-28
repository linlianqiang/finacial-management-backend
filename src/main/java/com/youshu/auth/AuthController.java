package com.youshu.auth;

import com.youshu.common.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;

    public AuthController(AuthService auth) { this.auth = auth; }

    @PostMapping("/wechat/login")
    public ApiResponse<AuthService.LoginResult> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(auth.login(request.code()));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(@RequestAttribute(AuthWebConfig.SESSION_ATTRIBUTE) AuthService.Session session) {
        auth.logout(session);
        return ApiResponse.ok(null);
    }

    @GetMapping("/me")
    public ApiResponse<AuthService.UserView> me(@RequestAttribute(AuthWebConfig.SESSION_ATTRIBUTE) AuthService.Session session) {
        return ApiResponse.ok(session.user());
    }

    public record LoginRequest(@NotBlank @Size(max = 256) String code) {}
}
