package com.chatbetter.knowledge;

import java.util.List;

public record UploadResponse(List<DocumentResponse> documents, List<UploadError> errors) {

    public record UploadError(String fileName, String message) {
    }
}
