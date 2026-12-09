package com.collab.util;

import java.util.UUID;

public final class AvatarColors {

    private static final String[] PALETTE = {
            "#6366F1", "#EC4899", "#14B8A6", "#F59E0B", "#8B5CF6",
            "#EF4444", "#10B981", "#3B82F6", "#F97316", "#06B6D4"
    };

    private AvatarColors() {
    }

    public static String forId(UUID id) {
        int index = Math.floorMod(id.hashCode(), PALETTE.length);
        return PALETTE[index];
    }
}
