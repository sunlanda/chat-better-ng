package com.chatbetter.auth;

import com.chatbetter.common.ApiException;
import com.chatbetter.common.RateLimiter;
import com.chatbetter.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final RateLimiter rateLimiter;
    private final AppProperties properties;

    public AuthController(AuthService authService, RateLimiter rateLimiter, AppProperties properties) {
        this.authService = authService;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request,
                                               HttpServletRequest httpRequest) {
        if (properties.getRateLimit().isEnabled()
                && !rateLimiter.allow("login:" + httpRequest.getRemoteAddr(),
                properties.getRateLimit().getLoginPerMinute(),
                properties.getRateLimit().getLoginBurst())) {
            throw ApiException.tooManyRequests("登录尝试过于频繁，请稍后再试");
        }
        return ResponseEntity.ok(authService.login(request));
    }

    @GetMapping("/me")
    public ResponseEntity<MeResponse> me(Authentication authentication) {
        AuthPrincipal principal = (AuthPrincipal) authentication.getPrincipal();
        return ResponseEntity.ok(authService.me(principal));
    }

    @PostMapping("/password")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request,
                                               Authentication authentication) {
        AuthPrincipal principal = (AuthPrincipal) authentication.getPrincipal();
        authService.changePassword(principal, request);
        return ResponseEntity.noContent().build();
    }
}
