package com.collab.websocket;

import com.collab.config.CollabProperties;
import com.collab.dto.realtime.CursorBroadcast;
import com.collab.dto.realtime.PresenceMessage;
import com.collab.dto.realtime.PresenceUser;
import com.collab.redis.RedisChannels;
import com.collab.redis.RedisPublisher;
import com.collab.security.UserPrincipal;
import com.collab.util.AvatarColors;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Presence and cursor tracking.
 *
 * <p>Redis holds one hash per document, keyed by session id, with a TTL
 * refreshed by heartbeats. A local mirror is always maintained so presence
 * continues to work for users on this node if Redis is temporarily down. Stale
 * entries are removed by the scheduled cleanup job and filtered on read.</p>
 */
@Service
public class PresenceService {

    private static final Logger log = LoggerFactory.getLogger(PresenceService.class);
    private static final String KEY_PREFIX = "collab:presence:";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final CollabProperties properties;
    private final RedisPublisher redisPublisher;
    private final MessagingService messagingService;
    private final Map<UUID, Map<String, PresenceEntry>> localPresence = new ConcurrentHashMap<>();

    public PresenceService(StringRedisTemplate redisTemplate,
                           ObjectMapper objectMapper,
                           CollabProperties properties,
                           RedisPublisher redisPublisher,
                           MessagingService messagingService) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.redisPublisher = redisPublisher;
        this.messagingService = messagingService;
    }

    public List<PresenceUser> join(UUID documentId, UserPrincipal user, String sessionId) {
        Instant now = Instant.now();
        PresenceUser presenceUser = new PresenceUser(
                user.id(), user.displayName(), AvatarColors.forId(user.id()), sessionId, now);
        PresenceEntry entry = new PresenceEntry(presenceUser, now.plus(ttl()));
        localPresence.computeIfAbsent(documentId, ignored -> new ConcurrentHashMap<>())
                .put(sessionId, entry);
        writeRedis(documentId, sessionId, entry);
        broadcastPresence(documentId);
        return users(documentId);
    }

    public void leave(UUID documentId, String sessionId) {
        Map<String, PresenceEntry> entries = localPresence.get(documentId);
        if (entries != null) {
            entries.remove(sessionId);
            if (entries.isEmpty()) {
                localPresence.remove(documentId);
            }
        }
        try {
            redisTemplate.opsForHash().delete(key(documentId), sessionId);
        } catch (RuntimeException exception) {
            log.debug("Could not remove presence from Redis: {}", exception.getMessage());
        }
        broadcastPresence(documentId);
    }

    public void heartbeat(UUID documentId, UserPrincipal user, String sessionId) {
        Instant now = Instant.now();
        PresenceEntry entry = localPresence
                .computeIfAbsent(documentId, ignored -> new ConcurrentHashMap<>())
                .compute(sessionId, (ignored, existing) -> {
                    PresenceUser presenceUser = existing != null
                            ? existing.user()
                            : new PresenceUser(user.id(), user.displayName(),
                                    AvatarColors.forId(user.id()), sessionId, now);
                    return new PresenceEntry(presenceUser, now.plus(ttl()));
                });
        writeRedis(documentId, sessionId, entry);
    }

    public void cursor(UUID documentId, UserPrincipal user, String sessionId, int index, int length) {
        heartbeat(documentId, user, sessionId);
        CursorBroadcast cursor = new CursorBroadcast(
                "cursor",
                documentId,
                user.id(),
                user.displayName(),
                AvatarColors.forId(user.id()),
                sessionId,
                Math.max(0, index),
                Math.max(0, length),
                properties.nodeId());
        messagingService.broadcastCursor(cursor);
        redisPublisher.publish(RedisChannels.CURSORS, cursor);
    }

    public List<PresenceUser> users(UUID documentId) {
        Instant now = Instant.now();
        try {
            Map<Object, Object> raw = redisTemplate.opsForHash().entries(key(documentId));
            List<PresenceEntry> entries = new ArrayList<>();
            for (Object value : raw.values()) {
                PresenceEntry entry = parse(value.toString());
                if (entry != null && entry.expiresAt().isAfter(now)) {
                    entries.add(entry);
                }
            }
            if (!entries.isEmpty()) {
                return dedupe(entries);
            }
        } catch (RuntimeException exception) {
            log.debug("Presence read from Redis failed: {}", exception.getMessage());
        }
        Map<String, PresenceEntry> local = localPresence.get(documentId);
        if (local == null) {
            return List.of();
        }
        return dedupe(local.values().stream()
                .filter(entry -> entry.expiresAt().isAfter(now))
                .toList());
    }

    public int activePresenceSessions() {
        return localPresence.values().stream().mapToInt(Map::size).sum();
    }

    @Scheduled(fixedDelayString = "${collab.presence.cleanup-interval:PT15S}")
    public void cleanup() {
        Instant now = Instant.now();
        localPresence.entrySet().removeIf(documentEntry -> {
            documentEntry.getValue().entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
            return documentEntry.getValue().isEmpty();
        });
        try (Cursor<String> cursor = redisTemplate.scan(ScanOptions.scanOptions()
                .match(KEY_PREFIX + "*")
                .count(100)
                .build())) {
            while (cursor.hasNext()) {
                String redisKey = cursor.next();
                Map<Object, Object> raw = redisTemplate.opsForHash().entries(redisKey);
                for (Map.Entry<Object, Object> entry : raw.entrySet()) {
                    PresenceEntry presence = parse(entry.getValue().toString());
                    if (presence == null || !presence.expiresAt().isAfter(now)) {
                        redisTemplate.opsForHash().delete(redisKey, entry.getKey());
                    }
                }
                if (raw.isEmpty()) {
                    redisTemplate.delete(redisKey);
                }
            }
        } catch (RuntimeException exception) {
            log.debug("Presence cleanup skipped: {}", exception.getMessage());
        }
    }

    private void writeRedis(UUID documentId, String sessionId, PresenceEntry entry) {
        try {
            String key = key(documentId);
            redisTemplate.opsForHash().put(key, sessionId, objectMapper.writeValueAsString(entry));
            redisTemplate.expire(key, ttl());
        } catch (Exception exception) {
            log.debug("Could not write presence to Redis: {}", exception.getMessage());
        }
    }

    private void broadcastPresence(UUID documentId) {
        PresenceMessage message = new PresenceMessage(
                "presence", documentId, users(documentId), properties.nodeId());
        messagingService.broadcastPresence(message);
        redisPublisher.publish(RedisChannels.PRESENCE, message);
    }

    private List<PresenceUser> dedupe(List<PresenceEntry> entries) {
        Map<UUID, PresenceEntry> byUser = new LinkedHashMap<>();
        entries.stream()
                .sorted(Comparator.comparing(entry -> entry.user().joinedAt()))
                .forEach(entry -> byUser.putIfAbsent(entry.user().userId(), entry));
        return byUser.values().stream().map(PresenceEntry::user).toList();
    }

    private PresenceEntry parse(String json) {
        try {
            return objectMapper.readValue(json, PresenceEntry.class);
        } catch (Exception exception) {
            log.debug("Ignoring malformed presence entry: {}", exception.getMessage());
            return null;
        }
    }

    private Duration ttl() {
        Duration configured = properties.presence().ttl();
        return configured == null || configured.isNegative() || configured.isZero()
                ? Duration.ofSeconds(30)
                : configured;
    }

    private String key(UUID documentId) {
        return KEY_PREFIX + documentId;
    }
}
