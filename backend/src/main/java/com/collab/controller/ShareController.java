package com.collab.controller;

import com.collab.dto.document.CollaboratorResponse;
import com.collab.dto.share.InviteAcceptResponse;
import com.collab.dto.share.InvitePreview;
import com.collab.dto.share.ShareRequest;
import com.collab.dto.share.ShareResponse;
import com.collab.security.UserPrincipal;
import com.collab.service.ShareService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class ShareController {

    private final ShareService shareService;

    public ShareController(ShareService shareService) {
        this.shareService = shareService;
    }

    @PostMapping("/documents/{documentId}/share")
    public ShareResponse share(@AuthenticationPrincipal UserPrincipal principal,
                               @PathVariable UUID documentId,
                               @Valid @RequestBody ShareRequest request) {
        return shareService.share(principal.id(), documentId, request);
    }

    @GetMapping("/documents/{documentId}/collaborators")
    public List<CollaboratorResponse> collaborators(@AuthenticationPrincipal UserPrincipal principal,
                                                    @PathVariable UUID documentId) {
        return shareService.listCollaborators(principal.id(), documentId);
    }

    @DeleteMapping("/documents/{documentId}/collaborators/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeCollaborator(@AuthenticationPrincipal UserPrincipal principal,
                                   @PathVariable UUID documentId,
                                   @PathVariable UUID userId) {
        shareService.removeCollaborator(principal.id(), documentId, userId);
    }

    @GetMapping("/invites/{token}")
    public InvitePreview previewInvite(@AuthenticationPrincipal UserPrincipal principal,
                                       @PathVariable String token) {
        return shareService.previewInvite(principal.id(), token);
    }

    @PostMapping("/invites/{token}/accept")
    public InviteAcceptResponse acceptInvite(@AuthenticationPrincipal UserPrincipal principal,
                                             @PathVariable String token) {
        return shareService.acceptInvite(principal.id(), token);
    }
}
