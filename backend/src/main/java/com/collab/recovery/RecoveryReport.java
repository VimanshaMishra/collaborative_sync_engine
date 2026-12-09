package com.collab.recovery;

import java.util.UUID;

/** Result of a recovery preview or repair. */
public record RecoveryReport(
        UUID documentId,
        String title,
        long currentVersion,
        long snapshotVersion,
        long recoveredVersion,
        String source,
        int eventsReplayed,
        boolean matchesCurrent,
        boolean repaired,
        long newVersion,
        String message) {
}
