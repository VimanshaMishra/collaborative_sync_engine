package com.collab.dto.version;

import jakarta.validation.constraints.Size;

public record CreateVersionRequest(@Size(max = 255) String label) {
}
