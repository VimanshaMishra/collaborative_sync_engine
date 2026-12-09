package com.collab.service;

import com.collab.config.CollabProperties;
import com.collab.dto.document.CollaboratorResponse;
import com.collab.dto.share.InviteAcceptResponse;
import com.collab.dto.share.InvitePreview;
import com.collab.dto.share.ShareRequest;
import com.collab.dto.share.ShareResponse;
import com.collab.entity.Document;
import com.collab.entity.DocumentInvite;
import com.collab.entity.DocumentPermission;
import com.collab.entity.PermissionRole;
import com.collab.entity.User;
import com.collab.exception.BadRequestException;
import com.collab.exception.ConflictException;
import com.collab.exception.NotFoundException;
import com.collab.repository.DocumentInviteRepository;
import com.collab.repository.DocumentPermissionRepository;
import com.collab.repository.DocumentRepository;
import com.collab.repository.UserRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Service
public class ShareService {

    private final DocumentRepository documentRepository;
    private final DocumentPermissionRepository permissionRepository;
    private final DocumentInviteRepository inviteRepository;
    private final UserRepository userRepository;
    private final PermissionService permissionService;
    private final CollabProperties properties;
    private final SecureRandom secureRandom = new SecureRandom();

    public ShareService(DocumentRepository documentRepository,
                        DocumentPermissionRepository permissionRepository,
                        DocumentInviteRepository inviteRepository,
                        UserRepository userRepository,
                        PermissionService permissionService,
                        CollabProperties properties) {
        this.documentRepository = documentRepository;
        this.permissionRepository = permissionRepository;
        this.inviteRepository = inviteRepository;
        this.userRepository = userRepository;
        this.permissionService = permissionService;
        this.properties = properties;
    }

    @Transactional
    public ShareResponse share(UUID actorId, UUID documentId, ShareRequest request) {
        permissionService.requireManage(actorId, documentId);
        if (request.role() == PermissionRole.OWNER) {
            throw new BadRequestException("Ownership cannot be granted through sharing");
        }
        Document document = documentRepository.findById(documentId)
                .orElseThrow(() -> new NotFoundException("Document not found"));

        if (request.email() == null || request.email().isBlank()) {
            return createInvite(document, request.role(), request.expiresInHours());
        }

        User target = userRepository.findByEmailIgnoreCase(request.email().trim()).orElse(null);
        if (target == null) {
            // Unknown email: return a link the recipient can accept after registering.
            return createInvite(document, request.role(), request.expiresInHours());
        }
        if (target.getId().equals(document.getOwner().getId())) {
            throw new ConflictException("The document owner already has full access");
        }

        DocumentPermission permission = permissionRepository
                .findByDocumentIdAndUserId(documentId, target.getId())
                .orElseGet(() -> new DocumentPermission(
                        UUID.randomUUID(), document, target, request.role()));
        permission.setRole(request.role());
        permissionRepository.save(permission);
        permissionService.evict(documentId);

        return new ShareResponse("collaborator", toCollaborator(permission), null, null, null);
    }

    @Transactional(readOnly = true)
    public List<CollaboratorResponse> listCollaborators(UUID actorId, UUID documentId) {
        permissionService.requireView(actorId, documentId);
        return permissionRepository.findCollaborators(documentId).stream()
                .map(this::toCollaborator)
                .toList();
    }

    @Transactional
    public void removeCollaborator(UUID actorId, UUID documentId, UUID collaboratorId) {
        permissionService.requireManage(actorId, documentId);
        DocumentPermission permission = permissionRepository
                .findByDocumentIdAndUserId(documentId, collaboratorId)
                .orElseThrow(() -> new NotFoundException("Collaborator not found"));
        if (permission.getRole() == PermissionRole.OWNER) {
            throw new ConflictException("The document owner cannot be removed");
        }
        permissionRepository.delete(permission);
        permissionService.evict(documentId);
    }

    @Transactional(readOnly = true)
    public InvitePreview previewInvite(UUID userId, String token) {
        DocumentInvite invite = requireValidInvite(token);
        boolean alreadyCollaborator = permissionRepository
                .findByDocumentIdAndUserId(invite.getDocument().getId(), userId)
                .isPresent();
        return new InvitePreview(
                invite.getDocument().getId(),
                invite.getDocument().getTitle(),
                invite.getRole(),
                invite.getExpiresAt(),
                alreadyCollaborator);
    }

    @Transactional
    public InviteAcceptResponse acceptInvite(UUID userId, String token) {
        DocumentInvite invite = requireValidInvite(token);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("User not found"));
        Document document = invite.getDocument();

        DocumentPermission permission = permissionRepository
                .findByDocumentIdAndUserId(document.getId(), userId)
                .orElse(null);
        if (permission == null) {
            permission = new DocumentPermission(UUID.randomUUID(), document, user, invite.getRole());
            permissionRepository.save(permission);
        } else if (permission.getRole() == PermissionRole.VIEWER && invite.getRole().canEdit()) {
            permission.setRole(PermissionRole.EDITOR);
        }
        permissionService.evict(document.getId());
        return new InviteAcceptResponse(document.getId(), document.getTitle(), permission.getRole());
    }

    private ShareResponse createInvite(Document document, PermissionRole role, Integer expiresInHours) {
        int hours = expiresInHours == null ? 72 : expiresInHours;
        byte[] bytes = new byte[24];
        secureRandom.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = Instant.now().plus(hours, ChronoUnit.HOURS);
        DocumentInvite invite = inviteRepository.save(new DocumentInvite(
                UUID.randomUUID(), document, token, role, document.getOwner(), expiresAt));
        String baseUrl = properties.frontendUrl().replaceAll("/$", "");
        return new ShareResponse(
                "invite", null, invite.getToken(), baseUrl + "/invite/" + invite.getToken(), expiresAt);
    }

    private DocumentInvite requireValidInvite(String token) {
        DocumentInvite invite = inviteRepository.findByToken(token)
                .orElseThrow(() -> new NotFoundException("Invitation not found"));
        if (invite.getExpiresAt().isBefore(Instant.now())) {
            throw new BadRequestException("Invitation has expired");
        }
        return invite;
    }

    private CollaboratorResponse toCollaborator(DocumentPermission permission) {
        User user = permission.getUser();
        return new CollaboratorResponse(
                user.getId(),
                user.getEmail(),
                user.getUsername(),
                user.getDisplayName(),
                user.getAvatarColor(),
                permission.getRole(),
                permission.getLastAccessedAt());
    }

    @Scheduled(fixedDelay = 3_600_000L)
    @Transactional
    public void deleteExpiredInvites() {
        inviteRepository.deleteByExpiresAtBefore(Instant.now());
    }
}
