package com.collab.redis;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Best-effort Redis pub/sub publisher. Redis is an acceleration/coordination
 * layer, never the source of truth: failures are logged and callers fall back
 * to local delivery, while PostgreSQL retains the committed operation.
 */
@Component
public class RedisPublisher {

    private static final Logger log = LoggerFactory.getLogger(RedisPublisher.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public RedisPublisher(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    public boolean publish(String channel, Object payload) {
        try {
            redisTemplate.convertAndSend(channel, objectMapper.writeValueAsString(payload));
            return true;
        } catch (JsonProcessingException exception) {
            log.error("Could not serialize Redis payload for channel {}", channel, exception);
            return false;
        } catch (RuntimeException exception) {
            log.warn("Redis publish to {} failed: {}", channel, exception.getMessage());
            return false;
        }
    }
}
