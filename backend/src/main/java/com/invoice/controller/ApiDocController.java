package com.invoice.controller;

import com.invoice.dto.ApiDocVersionResponse;
import com.invoice.dto.ApiResponse;
import com.invoice.entity.ApiDocVersion;
import com.invoice.exception.BusinessException;
import com.invoice.security.JwtUserPrincipal;
import com.invoice.security.RateLimitService;
import com.invoice.service.ApiDocService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 接口文档（OPENAPI.md）：
 * - /api-docs/**        登录用户在网页查看当前版本、历史版本并下载
 * - /api-docs/admin/**  管理员上传新版本、把历史版本恢复为当前版本（SecurityConfig 限定 ADMIN）
 */
@RestController
@RequestMapping("/api-docs")
public class ApiDocController {

    private final ApiDocService apiDocService;
    private final RateLimitService rateLimitService;

    public ApiDocController(ApiDocService apiDocService, RateLimitService rateLimitService) {
        this.apiDocService = apiDocService;
        this.rateLimitService = rateLimitService;
    }

    /** 当前版本信息与正文；尚未发布时 data 为 null */
    @GetMapping("/current")
    public ApiResponse<Map<String, Object>> current() {
        ApiDocVersion current = apiDocService.getCurrent();
        if (current == null) {
            return ApiResponse.success(null);
        }
        return ApiResponse.success(Map.of(
                "info", apiDocService.toResponse(current),
                "content", current.getContent()));
    }

    /** 全部版本（不含正文） */
    @GetMapping("/versions")
    public ApiResponse<List<ApiDocVersionResponse>> versions() {
        return ApiResponse.success(apiDocService.listVersions());
    }

    /** 指定版本正文（用于查看历史版本） */
    @GetMapping("/versions/{id}")
    public ApiResponse<Map<String, Object>> version(@PathVariable Long id) {
        ApiDocVersion doc = apiDocService.requireVersion(id);
        return ApiResponse.success(Map.of("info", apiDocService.toResponse(doc), "content", doc.getContent()));
    }

    /** 下载当前版本 OPENAPI.md */
    @GetMapping("/current/download")
    public ResponseEntity<byte[]> downloadCurrent(@AuthenticationPrincipal JwtUserPrincipal principal) {
        enforceRateLimit("api-doc-download:user:" + principal.userId());
        return ApiDocResponses.markdownAttachment(apiDocService.requireCurrent());
    }

    /** 下载指定版本 */
    @GetMapping("/versions/{id}/download")
    public ResponseEntity<byte[]> downloadVersion(@PathVariable Long id, @AuthenticationPrincipal JwtUserPrincipal principal) {
        enforceRateLimit("api-doc-download:user:" + principal.userId());
        return ApiDocResponses.markdownAttachment(apiDocService.requireVersion(id));
    }

    /** 管理员上传新版本（multipart：file、version、summary、publishAnnouncement） */
    @PostMapping("/admin/upload")
    public ApiResponse<ApiDocVersionResponse> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "version", required = false) String version,
            @RequestParam(value = "summary", required = false) String summary,
            @RequestParam(value = "publishAnnouncement", defaultValue = "true") boolean publishAnnouncement,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        ApiDocVersionResponse response = apiDocService.upload(file, version, summary, publishAnnouncement, principal.userId());
        return ApiResponse.success(publishAnnouncement ? "上传成功，已设为当前版本并发布公告" : "上传成功，已设为当前版本", response);
    }

    /** 管理员把历史版本恢复为当前版本 */
    @PutMapping("/admin/versions/{id}/current")
    public ApiResponse<ApiDocVersionResponse> setCurrent(@PathVariable Long id) {
        return ApiResponse.success("已设为当前版本", apiDocService.setCurrent(id));
    }

    private void enforceRateLimit(String key) {
        RateLimitService.RateLimitResult result = rateLimitService.tryAcquire(key, 60, Duration.ofMinutes(1));
        if (!result.allowed()) {
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, 42904, "下载过于频繁，请稍后再试", result.retryAfterSeconds());
        }
    }
}
