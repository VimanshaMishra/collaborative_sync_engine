package com.collab.dto.document;

import com.collab.ot.Delta;
import jakarta.validation.constraints.Size;

public record UpdateDocumentRequest(
        @Size(max = 255) String title,
        Delta content) {
}
