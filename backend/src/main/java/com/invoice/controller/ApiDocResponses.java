package com.invoice.controller;

import com.invoice.entity.ApiDocVersion;
import com.invoice.service.ApiDocService;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;

/**
 * 接口文档的 Markdown 响应：带版本号与 ETag（内容 SHA-256），If-None-Match 命中时返回 304
 */
final class ApiDocResponses {

    static final MediaType TEXT_MARKDOWN = new MediaType("text", "markdown", StandardCharsets.UTF_8);

    private ApiDocResponses() {
    }

    static String etagOf(ApiDocVersion doc) {
        return "\"" + doc.getContentSha256() + "\"";
    }

    static boolean matchesEtag(String ifNoneMatch, ApiDocVersion doc) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank()) {
            return false;
        }
        String etag = etagOf(doc);
        for (String candidate : ifNoneMatch.split(",")) {
            String value = candidate.trim();
            if (value.startsWith("W/")) {
                value = value.substring(2);
            }
            if ("*".equals(value) || etag.equals(value)) {
                return true;
            }
        }
        return false;
    }

    static ResponseEntity<byte[]> markdown(ApiDocVersion doc, String ifNoneMatch, boolean attachment) {
        HttpHeaders headers = new HttpHeaders();
        headers.setETag(etagOf(doc));
        headers.set("X-Doc-Version", doc.getVersion());
        headers.setCacheControl(CacheControl.noCache());
        if (matchesEtag(ifNoneMatch, doc)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).headers(headers).build();
        }
        headers.setContentType(TEXT_MARKDOWN);
        if (attachment) {
            headers.setContentDisposition(ContentDisposition.attachment()
                    .filename(ApiDocService.downloadFileName(doc), StandardCharsets.UTF_8).build());
        }
        headers.set("X-Content-Type-Options", "nosniff");
        return ResponseEntity.ok().headers(headers).body(doc.getContent().getBytes(StandardCharsets.UTF_8));
    }

    static ResponseEntity<byte[]> markdownAttachment(ApiDocVersion doc) {
        return markdown(doc, null, true);
    }
}
