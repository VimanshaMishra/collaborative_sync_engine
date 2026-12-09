package com.collab.controller;

import com.collab.recovery.RecoveryReport;
import com.collab.recovery.RecoveryService;
import com.collab.security.UserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/documents/{documentId}/recovery")
public class RecoveryController {

    private final RecoveryService recoveryService;

    public RecoveryController(RecoveryService recoveryService) {
        this.recoveryService = recoveryService;
    }

    /** Dry run: compares stored state with snapshot + replay without writing. */
    @GetMapping
    public RecoveryReport preview(@AuthenticationPrincipal UserPrincipal principal,
                                  @PathVariable UUID documentId) {
        return recoveryService.preview(principal.id(), documentId);
    }

    /** Repairs the document if the recovered state differs, as a normal OT edit. */
    @PostMapping
    public RecoveryReport repair(@AuthenticationPrincipal UserPrincipal principal,
                                 @PathVariable UUID documentId) {
        return recoveryService.repair(principal.id(), documentId);
    }
}
