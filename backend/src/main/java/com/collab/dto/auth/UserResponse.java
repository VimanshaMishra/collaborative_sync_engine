package com.collab.dto.auth;

import com.collab.entity.User;

import java.util.UUID;

public record UserResponse(
        UUID id,
        String email,
        String username,
        String displayName,
        String avatarColor) {

    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getUsername(),
                user.getDisplayName(), user.getAvatarColor());
    }
}
