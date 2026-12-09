package com.collab.recovery;

import com.collab.ot.Delta;
import com.collab.ot.RichTextDocument;

import java.util.List;

/**
 * Pure replay function used by snapshot reconstruction and recovery. Events
 * must be contiguous starting immediately after the base version. Duplicate
 * versions (possible with at-least-once Kafka delivery) are ignored; a gap is
 * an error because silently skipping an edit would corrupt the document.
 */
public final class DocumentReplay {

    public record Event(long version, Delta delta) {
    }

    public record Result(RichTextDocument content, long version, int applied) {
    }

    private DocumentReplay() {
    }

    public static Result replay(
            RichTextDocument base, long baseVersion, List<Event> events, long targetVersion) {
        if (targetVersion < baseVersion) {
            throw new IllegalArgumentException("Target version " + targetVersion
                    + " is older than base version " + baseVersion);
        }
        RichTextDocument current = base;
        long lastVersion = baseVersion;
        int applied = 0;
        for (Event event : events) {
            if (event.version() <= lastVersion) {
                continue; // Duplicate delivery.
            }
            if (event.version() != lastVersion + 1) {
                throw new IllegalStateException("Missing event version " + (lastVersion + 1)
                        + " while replaying (saw " + event.version() + ")");
            }
            current = event.delta().apply(current);
            lastVersion = event.version();
            applied++;
        }
        if (lastVersion != targetVersion) {
            throw new IllegalStateException("Replay reached version " + lastVersion
                    + " but target was " + targetVersion);
        }
        return new Result(current, lastVersion, applied);
    }
}
