package com.invoice.controller;

import com.invoice.dto.ApiResponse;
import com.invoice.dto.BatchInvoiceRequest;
import com.invoice.dto.BatchInvoiceResponse;
import com.invoice.dto.BatchUpdateProcessedRequest;
import com.invoice.dto.InvoiceRequest;
import com.invoice.dto.InvoiceResponse;
import com.invoice.exception.BusinessException;
import com.invoice.security.JwtUserPrincipal;
import com.invoice.security.RateLimitService;
import com.invoice.service.InvoiceService;
import com.invoice.utils.WebUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.invoice.dto.AdminUpdateInvoiceRequest;
import com.invoice.dto.RedFlushApplyRequest;
import com.invoice.dto.RedFlushConfirmRequest;
import com.invoice.dto.RedFlushRejectRequest;
import com.invoice.dto.UpdateInvoiceProcessedRequest;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

@RestController
@Validated
@RequestMapping("/invoices")
public class InvoiceController {

    @Value("${app.invoice.batch.user-limit:3}")
    private int batchUserLimit = 3;

    @Value("${app.invoice.batch.user-window-minutes:1}")
    private int batchUserWindowMinutes = 1;

    @Value("${app.invoice.batch.ip-limit:20}")
    private int batchIpLimit = 20;

    @Value("${app.invoice.batch.ip-window-minutes:5}")
    private int batchIpWindowMinutes = 5;

    private final InvoiceService invoiceService;
    private final RateLimitService rateLimitService;

    public InvoiceController(InvoiceService invoiceService, RateLimitService rateLimitService) {
        this.invoiceService = invoiceService;
        this.rateLimitService = rateLimitService;
    }

    @PostMapping
    public ApiResponse<InvoiceResponse> createInvoice(
            @Valid @RequestBody InvoiceRequest request,
            @RequestHeader("Idempotency-Key")
            @Pattern(regexp = "^[A-Za-z0-9._:-]{16,64}$", message = "Idempotency-Key 格式不正确")
            String idempotencyKey,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        RateLimitService.RateLimitResult rateLimit = rateLimitService.tryAcquire(
                "invoice-create:" + principal.userId(), 10, Duration.ofMinutes(1));
        if (!rateLimit.allowed()) {
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, 42902,
                    "发票申请提交过于频繁，请稍后再试", rateLimit.retryAfterSeconds());
        }

        InvoiceResponse invoice = "ADMIN".equals(principal.role())
                ? invoiceService.createInvoice(
                        principal.userId(), principal.role(), idempotencyKey, request.getCompanyName(),
                        request.getTaxNumber(), request.getAmount(),
                        request.getInvoiceType(), request.getInvoiceCategory(), request.getSellerCompany(), request.getRemark(),
                        request.getSpecification(), request.getUnit(), request.getTaxRate(),
                        request.getQuantity(), request.getUnitPrice())
                : invoiceService.createInvoice(
                        principal.userId(), "USER", idempotencyKey, request.getCompanyName(),
                        request.getTaxNumber(), request.getAmount(),
                        request.getInvoiceType(), request.getInvoiceCategory(), request.getSellerCompany(), request.getRemark(),
                        request.getSpecification(), request.getUnit(), request.getTaxRate(),
                        request.getQuantity(), request.getUnitPrice());
        return ApiResponse.success("申请成功", invoice);
    }

    @PostMapping("/batch")
    public ApiResponse<BatchInvoiceResponse> createInvoicesBatch(
            @Valid @RequestBody BatchInvoiceRequest request,
            @RequestHeader("Idempotency-Key")
            @Pattern(regexp = "^[A-Za-z0-9._:-]{16,64}$", message = "Idempotency-Key 格式不正确")
            String idempotencyKey,
            @AuthenticationPrincipal JwtUserPrincipal principal,
            HttpServletRequest httpRequest) {
        RateLimitService.RateLimitResult rateLimit = rateLimitService.tryAcquire(
                "invoice-batch:user:" + principal.userId(), batchUserLimit,
                Duration.ofMinutes(batchUserWindowMinutes));
        if (!rateLimit.allowed()) {
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, 42902,
                    "批量申请提交过于频繁，请稍后再试", rateLimit.retryAfterSeconds());
        }

        RateLimitService.RateLimitResult ipRateLimit = rateLimitService.tryAcquire(
                "invoice-batch:ip:" + WebUtils.extractClientIp(httpRequest), batchIpLimit,
                Duration.ofMinutes(batchIpWindowMinutes));
        if (!ipRateLimit.allowed()) {
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, 42902,
                    "当前网络批量申请过于频繁，请稍后再试", ipRateLimit.retryAfterSeconds());
        }

        boolean isAdmin = "ADMIN".equals(principal.role());
        BatchInvoiceResponse response = Boolean.TRUE.equals(request.getDuplicateInvoiceRequest())
                ? (isAdmin
                        ? invoiceService.createInvoicesBatch(principal.userId(), principal.role(), idempotencyKey, request.getItems(), "MANUAL", true)
                        : invoiceService.createInvoicesBatch(principal.userId(), idempotencyKey, request.getItems(), "MANUAL", true))
                : (isAdmin
                        ? invoiceService.createInvoicesBatch(principal.userId(), principal.role(), idempotencyKey, request.getItems(), "MANUAL")
                        : invoiceService.createInvoicesBatch(principal.userId(), idempotencyKey, request.getItems(), "MANUAL"));
        return ApiResponse.success("批量申请成功", response);
    }

    @GetMapping("/my")
    public ApiResponse<List<InvoiceResponse>> getMyInvoices(
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        return ApiResponse.success(invoiceService.getInvoicesByUserId(principal.userId()));
    }

    @GetMapping("/admin/all")
    public ApiResponse<List<InvoiceResponse>> getAllInvoices() {
        return ApiResponse.success(invoiceService.getAllInvoices());
    }

    @GetMapping("/admin/dashboard")
    public ApiResponse<com.invoice.dto.DashboardStats> getDashboardStats() {
        return ApiResponse.success(invoiceService.getDashboardStats());
    }

    @PutMapping("/admin/{id}")
    public ApiResponse<InvoiceResponse> updateInvoice(
            @PathVariable Long id,
            @Valid @RequestBody AdminUpdateInvoiceRequest request,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        enforceRateLimit(
                "invoice-update:user:" + principal.userId(),
                30, Duration.ofMinutes(1), 42905, "修改发票信息过于频繁，请稍后再试");
        InvoiceResponse invoice = invoiceService.adminUpdateInvoice(
                id,
                request.getCompanyName(),
                request.getTaxNumber(),
                request.getAmount(),
                request.getInvoiceType(),
                request.getInvoiceCategory(),
                request.getSellerCompany(),
                request.getRemark(),
                principal.userId(),
                request.getSpecification(),
                request.getUnit(),
                request.getTaxRate(),
                request.getQuantity(),
                request.getUnitPrice(),
                request.getClearQuantityAndUnitPrice());
        return ApiResponse.success("修改成功", invoice);
    }

    @PutMapping("/{id}/processed")
    public ApiResponse<InvoiceResponse> updateInvoiceProcessed(
            @PathVariable Long id,
            @Valid @RequestBody UpdateInvoiceProcessedRequest request,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        enforceRateLimit(
                "invoice-processed:user:" + principal.userId(),
                60, Duration.ofMinutes(1), 42905, "操作过于频繁，请稍后再试");
        boolean isAdminOrClerk = "ADMIN".equals(principal.role()) || "INVOICE_CLERK".equals(principal.role());
        InvoiceResponse invoice = invoiceService.updateInvoiceProcessed(
                id, principal.userId(), isAdminOrClerk, request.getIsProcessed());
        return ApiResponse.success("更新成功", invoice);
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<InvoiceResponse> cancelInvoice(
            @PathVariable Long id,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        enforceRateLimit(
                "invoice-cancel:user:" + principal.userId(),
                10, Duration.ofMinutes(1), 42905, "取消操作过于频繁，请稍后再试");
        boolean isAdmin = "ADMIN".equals(principal.role());
        InvoiceResponse invoice = invoiceService.cancelInvoice(id, principal.userId(), isAdmin);
        return ApiResponse.success("取消成功", invoice);
    }

    @PostMapping("/{id}/red-flush/apply")
    public ApiResponse<InvoiceResponse> applyRedFlush(
            @PathVariable Long id,
            @Valid @RequestBody RedFlushApplyRequest request,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        enforceRateLimit(
                "invoice-red-flush-apply:user:" + principal.userId(),
                10, Duration.ofMinutes(1), 42905, "红冲申请提交过于频繁，请稍后再试");
        InvoiceResponse invoice = invoiceService.applyRedFlush(id, principal.userId(), request.getReason());
        return ApiResponse.success("红冲申请提交成功", invoice);
    }

    @GetMapping("/admin/red-flush/pending-count")
    public ApiResponse<Long> getPendingRedFlushCount(
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        return ApiResponse.success(invoiceService.getPendingRedFlushCount());
    }

    @PostMapping("/admin/{id}/red-flush/confirm")
    public ApiResponse<InvoiceResponse> confirmRedFlush(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) RedFlushConfirmRequest request,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        enforceRateLimit(
                "invoice-red-flush-confirm:user:" + principal.userId(),
                30, Duration.ofMinutes(1), 42905, "操作过于频繁，请稍后再试");
        String remark = request != null ? request.getRemark() : null;
        InvoiceResponse invoice = invoiceService.confirmRedFlush(id, principal.userId(), remark);
        return ApiResponse.success("发票红冲标记成功，已退还额度", invoice);
    }

    @PostMapping("/admin/{id}/red-flush/reject")
    public ApiResponse<InvoiceResponse> rejectRedFlush(
            @PathVariable Long id,
            @Valid @RequestBody RedFlushRejectRequest request,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        enforceRateLimit(
                "invoice-red-flush-reject:user:" + principal.userId(),
                30, Duration.ofMinutes(1), 42905, "操作过于频繁，请稍后再试");
        InvoiceResponse invoice = invoiceService.rejectRedFlush(id, principal.userId(), request.getReason());
        return ApiResponse.success("已驳回红冲申请", invoice);
    }

    @PutMapping("/batch/processed")
    public ApiResponse<Integer> batchUpdateInvoiceProcessed(
            @Valid @RequestBody BatchUpdateProcessedRequest request,
            @AuthenticationPrincipal JwtUserPrincipal principal) {
        enforceRateLimit(
                "invoice-batch-processed:user:" + principal.userId(),
                30, Duration.ofMinutes(1), 42905, "操作过于频繁，请稍后再试");
        boolean isAdminOrClerk = "ADMIN".equals(principal.role()) || "INVOICE_CLERK".equals(principal.role());
        int count = invoiceService.batchUpdateInvoiceProcessed(
                request.getInvoiceIds(), principal.userId(), isAdminOrClerk, request.getIsProcessed());
        return ApiResponse.success("批量更新成功", count);
    }

    @PostMapping("/admin/{id}/upload")
    public ApiResponse<InvoiceResponse> uploadInvoice(
            @PathVariable Long id,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal JwtUserPrincipal principal,
            HttpServletRequest request) {
        enforceRateLimit(
                "invoice-upload:user:" + principal.userId(),
                20, Duration.ofMinutes(5), 42903, "发票上传过于频繁，请稍后再试");
        enforceRateLimit(
                "invoice-upload:ip:" + WebUtils.extractClientIp(request),
                40, Duration.ofMinutes(5), 42903, "当前网络上传过于频繁，请稍后再试");
        return ApiResponse.success("上传成功", invoiceService.uploadInvoiceFile(id, file, principal.userId()));
    }

    @GetMapping("/{id}/preview")
    public ResponseEntity<Resource> previewInvoice(
            @PathVariable Long id,
            @AuthenticationPrincipal JwtUserPrincipal principal,
            HttpServletRequest request) {
        enforceFileReadLimits(id, principal.userId(), WebUtils.extractClientIp(request));
        boolean isAdminOrClerk = "ADMIN".equals(principal.role()) || "INVOICE_CLERK".equals(principal.role());
        InvoiceService.InvoiceDownload download = invoiceService.previewInvoiceFile(
                id, principal.userId(), isAdminOrClerk);

        ContentDisposition disposition = ContentDisposition.inline()
                .filename(download.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(download.contentType()))
                .contentLength(download.contentLength())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(download.resource());
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> downloadInvoice(
            @PathVariable Long id,
            @AuthenticationPrincipal JwtUserPrincipal principal,
            HttpServletRequest request) {
        enforceFileReadLimits(id, principal.userId(), WebUtils.extractClientIp(request));
        boolean isAdminOrClerk = "ADMIN".equals(principal.role()) || "INVOICE_CLERK".equals(principal.role());
        InvoiceService.InvoiceDownload download = invoiceService.downloadInvoiceFile(
                id, principal.userId(), isAdminOrClerk);

        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(download.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(download.contentType()))
                .contentLength(download.contentLength())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(download.resource());
    }

    private void enforceFileReadLimits(Long invoiceId, Long userId, String remoteAddress) {
        enforceRateLimit(
                "invoice-file:user:" + userId,
                120, Duration.ofMinutes(1), 42904, "发票文件访问过于频繁，请稍后再试");
        enforceRateLimit(
                "invoice-file:ip:" + remoteAddress,
                240, Duration.ofMinutes(1), 42904, "当前网络访问发票文件过于频繁，请稍后再试");
        enforceRateLimit(
                "invoice-file:item:" + userId + ":" + invoiceId,
                30, Duration.ofMinutes(1), 42904, "该发票访问过于频繁，请稍后再试");
    }

    private void enforceRateLimit(String key, int limit, Duration window, int code, String message) {
        RateLimitService.RateLimitResult result = rateLimitService.tryAcquire(key, limit, window);
        if (!result.allowed()) {
            throw new BusinessException(
                    HttpStatus.TOO_MANY_REQUESTS, code, message, result.retryAfterSeconds());
        }
    }
}
