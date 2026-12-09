package com.collab.service;

import com.collab.entity.DocumentPermission;
import com.collab.entity.PermissionRole;
import com.collab.exception.NotFoundException;
import com.collab.repository.DocumentPermissionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central authorization service. Roles are cached briefly to avoid a database
 * round-trip for every cursor/presence frame; mutations evict the cache.
 */
@Service
public class PermissionService {

    private static final Duration CACHE_TTL = Duration.ofSeconds(5);

    private record CachedRole(Optional<PermissionRole> role, Instant expiresAt) {
    }

    private final DocumentPermissionRepository permissionRepository;
    private final Map<String, CachedRole> cache = new ConcurrentHashMap<>();

    public PermissionService(DocumentPermissionRepository permissionRepository) {
        this.permissionRepository = permissionRepository;
    }

    @Transactional(readOnly = true)
    public Optional<PermissionRole> role(UUID userId, UUID documentId) {
        String key = key(userId, documentId);
        CachedRole cached = cache.get(key);
        Instant now = Instant.now();
        if (cached != null && cached.expiresAt().isAfter(now)) {
            return cached.role();
        }
        Optional<PermissionRole> role = permissionRepository.findByDocumentIdAndUserId(documentId, userId)
                .map(DocumentPermission::getRole);
        cache.put(key, new CachedRole(role, now.plus(CACHE_TTL)));
        return role;
    }

    @Transactional(readOnly = true)
    public DocumentPermission requireView(UUID userId, UUID documentId) {
        return require(userId, documentId, PermissionRole.VIEWER);
    }

    @Transactional(readOnly = true)
    public DocumentPermission requireEdit(UUID userId, UUID documentId) {
        return require(userId, documentId, PermissionRole.EDITOR);
    }

    @Transactional(readOnly = true)
    public DocumentPermission requireManage(UUID userId, UUID documentId) {
        return require(userId, documentId, PermissionRole.OWNER);
    }

    @Transactional(readOnly = true)
    public DocumentPermission require(UUID userId, UUID documentId, PermissionRole required) {
        DocumentPermission permission = permissionRepository.findByDocumentIdAndUserId(documentId, userId)
                .orElseThrow(() -> new NotFoundException("Document not found or access denied"));
        if (!permission.getRole().atLeast(required)) {
            throw new com.collab.exception.ForbiddenException("You need " + required + " access to this document");
        }
        return permission;
    }

    public boolean hasRole(UUID userId, UUID documentId, PermissionRole required) {
        return role(userId, documentId).map(role -> role.atLeast(required)).orElse(false);
    }

    public void evict(UUID documentId) {
        String suffix = ":" + documentId;
        cache.keySet().removeIf(key -> key.endsWith(suffix));
    }

    public void evictAll() {
        cache.clear();
    }

    private String key(UUID userId, UUID documentId) {
        return userId + ":" + documentId;
    }
}
