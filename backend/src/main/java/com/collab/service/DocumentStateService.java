package com.collab.service;

import com.collab.entity.Document;
import com.collab.exception.NotFoundException;
import com.collab.ot.Delta;
import com.collab.repository.DocumentRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Loads the authoritative document state for WebSocket init and resync. */
@Service
public class DocumentStateService {

    public record State(UUID documentId, String title, long version, Delta content) {
    }

    private final DocumentRepository documentRepository;
    private final ObjectMapper objectMapper;

    public DocumentStateService(DocumentRepository documentRepository, ObjectMapper objectMapper) {
        this.documentRepository = documentRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public State load(UUID documentId) {
        Document document = documentRepository.findById(documentId)
                .orElseThrow(() -> new NotFoundException("Document not found"));
        return new State(document.getId(), document.getTitle(), document.getVersion(), parse(document.getContent()));
    }

    private Delta parse(String json) {
        try {
            return objectMapper.readValue(json, Delta.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Corrupt document content JSON", exception);
        }
    }
}
