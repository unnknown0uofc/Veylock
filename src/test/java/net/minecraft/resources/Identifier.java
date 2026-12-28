// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.resources;

public record Identifier(String namespace, String path) {
    @Override
    public String toString() {
        return namespace + ":" + path;
    }
}
