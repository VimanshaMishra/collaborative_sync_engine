package com.collab.redis;

/** Redis channel names used for cross-instance communication. */
public final class RedisChannels {

    public static final String DELETIONS = "collab:deletions";
    public static final String DOCUMENT_EVENTS = "collab:doc-events";
    public static final String PRESENCE = "collab:presence";
    public static final String CURSORS = "collab:cursors";
    public static final String ROUTE_PREFIX = "collab:route:";
    public static final String ROUTE_ERRORS = "collab:route-errors";
    public static final String ACKS = "collab:acks";

    private RedisChannels() {
    }

    public static String routeChannel(String nodeId) {
        return ROUTE_PREFIX + nodeId;
    }
}
