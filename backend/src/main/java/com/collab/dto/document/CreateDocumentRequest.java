package com.collab.dto.document;

import com.collab.entity.PermissionRole;
import com.collab.ot.Delta;
import jakarta.validation.constraints.Size;

public record CreateDocumentRequest(
        @Size(max = 255) String title,
        Delta content) {
}
