package com.invoice.dto;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 盖章文件响应
 */
@Data
public class SealDocumentResponse {
    
    private Long id;
    private Long userId;
    private String username;
    private String sourceFileName;
    private Long sourceFileSize;
    private String sourceFileExt;
    private String sealedFileName;
    private Long sealedFileSize;
    /** 盖章公司全称，V39 之前的记录为空（未指定） */
    private String sealCompany;
    /** 文件金额（元），V37 之前的记录为空 */
    private BigDecimal sealAmount;
    /** 实际扣除的服务费（元） */
    private BigDecimal feeAmount;
    private String status;
    private String rejectReason;
    private Long operatorId;
    private String operatorName;
    private Boolean isProcessed;
    private LocalDateTime completedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
