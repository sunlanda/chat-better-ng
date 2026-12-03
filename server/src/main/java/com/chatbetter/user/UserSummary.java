package com.chatbetter.user;

import java.util.UUID;

public record UserSummary(UUID id, String email, String displayName, UserRole role) {

    public static UserSummary from(User user) {
        return new UserSummary(user.getId(), user.getEmail(), user.getDisplayName(), user.getRole());
    }
}
