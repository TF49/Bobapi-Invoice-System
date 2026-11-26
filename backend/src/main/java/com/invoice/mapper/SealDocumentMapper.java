package com.invoice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.invoice.entity.SealDocument;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;

/**
 * 盖章文件管理 Mapper
 */
@Mapper
public interface SealDocumentMapper extends BaseMapper<SealDocument> {

    /**
     * 盖章业务汇总。有效工单 = 待盖章 + 已交付（撤销 / 驳回的服务费已全额退还，不计入收入）；
     * 按服务费区分计费档：≤ ¥10 为起步价（含 V37 之前未填文件金额的旧工单），> ¥10 为按文件金额 1% 计费
     */
    @Select("SELECT COUNT(*) AS totalCount, " +
            "COALESCE(SUM(CASE WHEN status = 'PENDING' THEN 1 ELSE 0 END), 0) AS pendingCount, " +
            "COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END), 0) AS completedCount, " +
            "COALESCE(SUM(CASE WHEN status = 'REJECTED' THEN 1 ELSE 0 END), 0) AS rejectedCount, " +
            "COALESCE(SUM(CASE WHEN status = 'CANCELLED' THEN 1 ELSE 0 END), 0) AS cancelledCount, " +
            "COALESCE(SUM(CASE WHEN status IN ('PENDING', 'COMPLETED') THEN COALESCE(seal_amount, 0) ELSE 0 END), 0) AS sealAmountTotal, " +
            "COALESCE(SUM(CASE WHEN status IN ('PENDING', 'COMPLETED') THEN fee_amount ELSE 0 END), 0) AS feeIncome, " +
            "COALESCE(SUM(CASE WHEN status IN ('PENDING', 'COMPLETED') AND fee_amount <= 10 THEN 1 ELSE 0 END), 0) AS minFeeCount, " +
            "COALESCE(SUM(CASE WHEN status IN ('PENDING', 'COMPLETED') AND fee_amount > 10 THEN 1 ELSE 0 END), 0) AS rateFeeCount, " +
            "COALESCE(SUM(CASE WHEN status IN ('PENDING', 'COMPLETED') AND seal_amount IS NULL THEN 1 ELSE 0 END), 0) AS legacyCount " +
            "FROM seal_document WHERE deleted = 0")
    SealServiceSummary selectSealServiceSummary();

    record SealServiceSummary(Long totalCount, Long pendingCount, Long completedCount, Long rejectedCount,
                              Long cancelledCount, BigDecimal sealAmountTotal, BigDecimal feeIncome,
                              Long minFeeCount, Long rateFeeCount, Long legacyCount) {
    }
}
