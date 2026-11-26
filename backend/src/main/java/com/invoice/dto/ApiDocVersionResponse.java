package com.invoice.dto;

import com.invoice.entity.ApiDocVersion;

import java.time.LocalDateTime;

/**
 * 接口文档版本信息（不含正文）
 */
public record ApiDocVersionResponse(
        Long id,
        String version,
        String summary,
        String fileName,
        Integer fileSize,
        String contentSha256,
        boolean current,
        String uploadedByName,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static ApiDocVersionResponse from(ApiDocVersion doc, String uploadedByName) {
        return new ApiDocVersionResponse(
                doc.getId(),
                doc.getVersion(),
                doc.getSummary(),
                doc.getFileName(),
                doc.getFileSize(),
                doc.getContentSha256(),
                Boolean.TRUE.equals(doc.getIsCurrent()),
                uploadedByName,
                doc.getCreatedAt(),
                doc.getUpdatedAt()
        );
    }
}
