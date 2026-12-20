package com.collab.redis;

import com.collab.config.CollabProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration
public class RedisConfig {

    private static final Logger log = LoggerFactory.getLogger(RedisConfig.class);

    @Bean
    public RedisMessageListenerContainer redisMessageListenerContainer(
            RedisConnectionFactory connectionFactory,
            RealtimeRedisListener listener,
            CollabProperties properties) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(listener, new ChannelTopic(RedisChannels.DOCUMENT_EVENTS));
        container.addMessageListener(listener, new ChannelTopic(RedisChannels.PRESENCE));
        container.addMessageListener(listener, new ChannelTopic(RedisChannels.CURSORS));
        container.addMessageListener(listener, new ChannelTopic(RedisChannels.ACKS));
        container.addMessageListener(listener, new ChannelTopic(RedisChannels.ROUTE_ERRORS));
        container.addMessageListener(listener,
                new ChannelTopic(RedisChannels.routeChannel(properties.nodeId())));
        container.addMessageListener(listener, new ChannelTopic(RedisChannels.DELETIONS));
        container.setRecoveryInterval(5_000L);
        container.setErrorHandler(throwable ->
                log.warn("Redis listener error: {}", throwable.getMessage()));
        return container;
    }
}
