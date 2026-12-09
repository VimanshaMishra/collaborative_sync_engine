package com.collab.entity;

/**
 * Role hierarchy for document access. OWNER can do everything, EDITOR can
 * change content, VIEWER can only read and receive live updates.
 */
public enum PermissionRole {
    OWNER,
    EDITOR,
    VIEWER;

    public boolean canView() {
        return true;
    }

    public boolean canEdit() {
        return this == OWNER || this == EDITOR;
    }

    public boolean canManage() {
        return this == OWNER;
    }

    public boolean atLeast(PermissionRole required) {
        return switch (required) {
            case VIEWER -> true;
            case EDITOR -> canEdit();
            case OWNER -> canManage();
        };
    }
}
