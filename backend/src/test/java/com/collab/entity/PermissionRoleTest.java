package com.collab.entity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PermissionRoleTest {

    @Test
    void enforcesRoleHierarchy() {
        assertThat(PermissionRole.OWNER.atLeast(PermissionRole.OWNER)).isTrue();
        assertThat(PermissionRole.OWNER.atLeast(PermissionRole.EDITOR)).isTrue();
        assertThat(PermissionRole.OWNER.atLeast(PermissionRole.VIEWER)).isTrue();

        assertThat(PermissionRole.EDITOR.atLeast(PermissionRole.OWNER)).isFalse();
        assertThat(PermissionRole.EDITOR.atLeast(PermissionRole.EDITOR)).isTrue();
        assertThat(PermissionRole.EDITOR.atLeast(PermissionRole.VIEWER)).isTrue();

        assertThat(PermissionRole.VIEWER.atLeast(PermissionRole.EDITOR)).isFalse();
        assertThat(PermissionRole.VIEWER.atLeast(PermissionRole.VIEWER)).isTrue();
    }

    @Test
    void exposesCapabilities() {
        assertThat(PermissionRole.OWNER.canManage()).isTrue();
        assertThat(PermissionRole.EDITOR.canManage()).isFalse();
        assertThat(PermissionRole.EDITOR.canEdit()).isTrue();
        assertThat(PermissionRole.VIEWER.canEdit()).isFalse();
    }
}
