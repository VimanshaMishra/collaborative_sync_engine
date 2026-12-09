package com.collab.dto.share;

import com.collab.entity.PermissionRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record ShareRequest(
        @Email String email,
        @NotNull PermissionRole role,
        @Min(1) @Max(720) Integer expiresInHours) {
}
