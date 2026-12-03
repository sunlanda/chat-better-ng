package com.chatbetter.storage;

import java.util.UUID;

public final class StorageKeys {

    private StorageKeys() {
    }

    public static String document(UUID tenantId, UUID documentId, String fileName) {
        return "tenants/" + tenantId + "/documents/" + documentId + "/" + safeName(fileName);
    }

    public static String safeName(String fileName) {
        String normalized = fileName == null ? "document" : fileName.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        if (slash >= 0) {
            normalized = normalized.substring(slash + 1);
        }
        normalized = normalized.replaceAll("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]", "_");
        if (normalized.isBlank() || normalized.equals(".") || normalized.equals("..")) {
            return "document";
        }
        return normalized.length() > 180 ? normalized.substring(normalized.length() - 180) : normalized;
    }
}
