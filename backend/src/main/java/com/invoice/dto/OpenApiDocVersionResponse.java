package com.invoice.dto;

/**
 * OpenAPI：当前接口文档版本信息（供下游程序轮询是否有更新）
 */
public record OpenApiDocVersionResponse(
        String version,
        String summary,
        String contentSha256,
        Integer fileSize,
        String publishedAt,
        String downloadPath
) {
}
