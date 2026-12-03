package com.chatbetter.auth;

import com.chatbetter.common.ApiException;
import com.chatbetter.tenant.Tenant;
import com.chatbetter.tenant.TenantContext;
import com.chatbetter.tenant.TenantRepository;
import com.chatbetter.tenant.TenantSummary;
import com.chatbetter.user.User;
import com.chatbetter.user.UserRepository;
import com.chatbetter.user.UserSummary;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private static final String GENERIC_LOGIN_ERROR = "租户、邮箱或密码不正确";

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final String dummyHash;

    public AuthService(TenantRepository tenantRepository,
                       UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    public LoginResponse login(LoginRequest request) {
        String slug = request.tenantSlug().trim().toLowerCase(Locale.ROOT);
        Tenant tenant = tenantRepository.findBySlug(slug)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", GENERIC_LOGIN_ERROR));
        if (!tenant.isEnabled()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "TENANT_DISABLED", "该租户已停用");
        }

        UUID previous = TenantContext.get();
        TenantContext.set(tenant.getId());
        try {
            User user = userRepository.findByEmailIgnoreCase(request.email().trim()).orElse(null);
            if (user == null) {
                passwordEncoder.matches(request.password(), dummyHash);
                throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", GENERIC_LOGIN_ERROR);
            }
            if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", GENERIC_LOGIN_ERROR);
            }
            if (!user.isEnabled()) {
                throw new ApiException(HttpStatus.FORBIDDEN, "USER_DISABLED", "该账号已停用");
            }
            user.setLastLoginAt(Instant.now());
            userRepository.save(user);

            JwtService.IssuedToken issued = jwtService.issue(user, tenant);
            return new LoginResponse(
                    issued.token(),
                    issued.expiresAt(),
                    UserSummary.from(user),
                    TenantSummary.from(tenant)
            );
        } finally {
            if (previous == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(previous);
            }
        }
    }

    public void changePassword(AuthPrincipal principal, ChangePasswordRequest request) {
        UUID previous = TenantContext.get();
        TenantContext.set(principal.tenantId());
        try {
            User user = userRepository.findById(principal.userId())
                    .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "账号不存在"));
            if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "CURRENT_PASSWORD_INVALID", "当前密码不正确");
            }
            if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "PASSWORD_UNCHANGED", "新密码不能与当前密码相同");
            }
            user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
            userRepository.save(user);
        } finally {
            if (previous == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(previous);
            }
        }
    }

    public MeResponse me(AuthPrincipal principal) {
        UUID previous = TenantContext.get();
        TenantContext.set(principal.tenantId());
        try {
            User user = userRepository.findById(principal.userId())
                    .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "账号不存在"));
            Tenant tenant = tenantRepository.findById(principal.tenantId())
                    .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "租户不存在"));
            return new MeResponse(UserSummary.from(user), TenantSummary.from(tenant));
        } finally {
            if (previous == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(previous);
            }
        }
    }
}
