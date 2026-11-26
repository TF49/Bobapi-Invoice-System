package com.invoice.controller;

import com.invoice.dto.ApiResponse;
import com.invoice.dto.OpenApiDocVersionResponse;
import com.invoice.entity.ApiDocVersion;
import com.invoice.exception.BusinessException;
import com.invoice.security.JwtUserPrincipal;
import com.invoice.security.RateLimitService;
import com.invoice.service.ApiDocService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * OpenAPI：下游程序凭 X-API-KEY 获取最新接口文档。
 * 建议先轮询 /version，版本号（或 contentSha256）变化后再拉取 /openapi.md 全文；
 * 拉取全文时带上 If-None-Match（上次响应的 ETag），文档未变化返回 304。
 */
@RestController
@RequestMapping("/open/v1/docs")
public class OpenApiDocController {

    static final String DOWNLOAD_PATH = "/api/open/v1/docs/openapi.md";

    private final ApiDocService apiDocService;
    private final RateLimitService rateLimitService;

    public OpenApiDocController(ApiDocService apiDocService, RateLimitService rateLimitService) {
        this.apiDocService = apiDocService;
        this.rateLimitService = rateLimitService;
    }

    /** 当前接口文档版本信息（体积小，适合定时轮询） */
    @GetMapping("/version")
    public ApiResponse<OpenApiDocVersionResponse> version(@AuthenticationPrincipal JwtUserPrincipal principal) {
        enforceRateLimit(principal);
        ApiDocVersion current = apiDocService.requireCurrent();
        return ApiResponse.success(new OpenApiDocVersionResponse(
                current.getVersion(),
                current.getSummary(),
                current.getContentSha256(),
                current.getFileSize(),
                current.getUpdatedAt() != null ? current.getUpdatedAt().toString() : null,
                DOWNLOAD_PATH));
    }

    /** 当前接口文档全文（text/markdown）；响应头 ETag、X-Doc-Version，If-None-Match 命中返回 304 */
    @GetMapping("/openapi.md")
    public ResponseEntity<byte[]> markdown(
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        enforceRateLimit(principal);
        return ApiDocResponses.markdown(apiDocService.requireCurrent(), ifNoneMatch, false);
    }

    private void enforceRateLimit(JwtUserPrincipal principal) {
        RateLimitService.RateLimitResult result = rateLimitService.tryAcquire(
                "open-api-doc:user:" + principal.userId(), 60, Duration.ofMinutes(1));
        if (!result.allowed()) {
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, 42905, "文档查询过于频繁，请稍后再试", result.retryAfterSeconds());
        }
    }
}
