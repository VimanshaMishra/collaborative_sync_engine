package com.collab.controller;

import com.collab.dto.document.CreateDocumentRequest;
import com.collab.dto.document.DocumentResponse;
import com.collab.dto.document.DocumentSummary;
import com.collab.dto.document.UpdateDocumentRequest;
import com.collab.security.UserPrincipal;
import com.collab.service.DocumentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    private final DocumentService documentService;

    public DocumentController(DocumentService documentService) {
        this.documentService = documentService;
    }

    @GetMapping
    public List<DocumentSummary> list(@AuthenticationPrincipal UserPrincipal principal,
                                      @RequestParam(required = false) String q) {
        return documentService.list(principal.id(), q);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentResponse create(@AuthenticationPrincipal UserPrincipal principal,
                                   @Valid @RequestBody CreateDocumentRequest request) {
        return documentService.create(principal.id(), request);
    }

    @GetMapping("/{documentId}")
    public DocumentResponse get(@AuthenticationPrincipal UserPrincipal principal,
                                @PathVariable UUID documentId) {
        return documentService.get(principal.id(), documentId);
    }

    @PutMapping("/{documentId}")
    public DocumentResponse update(@AuthenticationPrincipal UserPrincipal principal,
                                   @PathVariable UUID documentId,
                                   @Valid @RequestBody UpdateDocumentRequest request) {
        return documentService.update(principal.id(), documentId, request);
    }

    @DeleteMapping("/{documentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal UserPrincipal principal,
                       @PathVariable UUID documentId) {
        documentService.delete(principal.id(), documentId);
    }
}
