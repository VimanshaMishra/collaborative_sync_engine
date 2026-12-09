package com.collab.websocket;

import com.collab.entity.PermissionRole;
import com.collab.security.UserPrincipal;
import com.collab.service.PermissionService;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Authorizes STOMP frames at the channel boundary.
 *
 * <p>Clients may only subscribe to their user queues and to document topics for
 * documents they can view. Clients may only send to application destinations;
 * direct sends to broker topics would allow forging edits and are rejected.</p>
 */
@Component
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    private static final String DOCUMENT_TOPIC_PREFIX = "/topic/documents/";
    private static final String APP_DOCUMENT_PREFIX = "/app/documents/";

    private final PermissionService permissionService;

    public StompAuthChannelInterceptor(PermissionService permissionService) {
        this.permissionService = permissionService;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        StompCommand command = accessor.getCommand();
        if (command == StompCommand.DISCONNECT || command == StompCommand.UNSUBSCRIBE) {
            return message;
        }

        UserPrincipal principal = principal(accessor);
        if (principal == null) {
            throw new MessagingException("Authentication required");
        }
        if (command == StompCommand.CONNECT || command == StompCommand.STOMP) {
            return message;
        }

        String destination = accessor.getDestination();
        if (command == StompCommand.SUBSCRIBE) {
            authorizeSubscribe(principal, destination);
        } else if (command == StompCommand.SEND) {
            authorizeSend(principal, destination);
        }
        return message;
    }

    private void authorizeSubscribe(UserPrincipal principal, String destination) {
        if (destination == null) {
            throw new MessagingException("Subscription destination is required");
        }
        if (destination.startsWith("/user/queue/")) {
            return;
        }
        UUID documentId = documentId(destination, DOCUMENT_TOPIC_PREFIX);
        if (documentId == null) {
            throw new MessagingException("Subscription to " + destination + " is not allowed");
        }
        if (!permissionService.hasRole(principal.id(), documentId, PermissionRole.VIEWER)) {
            throw new MessagingException("You do not have access to this document");
        }
    }

    private void authorizeSend(UserPrincipal principal, String destination) {
        if (destination == null || !destination.startsWith("/app/")) {
            throw new MessagingException("Clients may only send to application destinations");
        }
        UUID documentId = documentId(destination, APP_DOCUMENT_PREFIX);
        if (documentId != null
                && !permissionService.hasRole(principal.id(), documentId, PermissionRole.VIEWER)) {
            throw new MessagingException("You do not have access to this document");
        }
    }

    private UserPrincipal principal(StompHeaderAccessor accessor) {
        return accessor.getUser() instanceof UserPrincipal user ? user : null;
    }

    private UUID documentId(String destination, String prefix) {
        if (!destination.startsWith(prefix)) {
            return null;
        }
        String remainder = destination.substring(prefix.length());
        int slash = remainder.indexOf('/');
        String id = slash >= 0 ? remainder.substring(0, slash) : remainder;
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
