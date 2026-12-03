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

    /** 工单所选盖章公司的起步价（与 SealCompany 一致）：科技公司 20 元，文化传播公司及未指定的旧工单 10 元 */
    String MIN_FEE_SQL = "(CASE WHEN seal_company = '成都宇联山海科技有限公司' THEN 20 ELSE 10 END)";

    /**
     * 盖章业务汇总。有效工单 = 待盖章 + 已交付（撤销 / 驳回的服务费已全额退还，不计入收入）；
     * 按服务费区分计费档：不超过所选盖章公司起步价的为起步价（科技公司 ¥20；文化传播公司及未指定公司的旧工单 ¥10，
     * 含 V37 之前未填文件金额的旧工单），超过起步价的为按文件金额比例计费。起步价与 SealCompany 保持一致
     */
    @Select("SELECT COUNT(*) AS totalCount, " +
            "COALESCE(SUM(CASE WHEN status = 'PENDING' THEN 1 ELSE 0 END), 0) AS pendingCount, " +
            "COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END), 0) AS completedCount, " +
            "COALESCE(SUM(CASE WHEN status = 'REJECTED' THEN 1 ELSE 0 END), 0) AS rejectedCount, " +
            "COALESCE(SUM(CASE WHEN status = 'CANCELLED' THEN 1 ELSE 0 END), 0) AS cancelledCount, " +
            "COALESCE(SUM(CASE WHEN status IN ('PENDING', 'COMPLETED') THEN COALESCE(seal_amount, 0) ELSE 0 END), 0) AS sealAmountTotal, " +
            "COALESCE(SUM(CASE WHEN status IN ('PENDING', 'COMPLETED') THEN fee_amount ELSE 0 END), 0) AS feeIncome, " +
            "COALESCE(SUM(CASE WHEN status IN ('PENDING', 'COMPLETED') AND fee_amount <= " + MIN_FEE_SQL + " THEN 1 ELSE 0 END), 0) AS minFeeCount, " +
            "COALESCE(SUM(CASE WHEN status IN ('PENDING', 'COMPLETED') AND fee_amount > " + MIN_FEE_SQL + " THEN 1 ELSE 0 END), 0) AS rateFeeCount, " +
            "COALESCE(SUM(CASE WHEN status IN ('PENDING', 'COMPLETED') AND seal_amount IS NULL THEN 1 ELSE 0 END), 0) AS legacyCount " +
            "FROM seal_document WHERE deleted = 0")
    SealServiceSummary selectSealServiceSummary();

    record SealServiceSummary(Long totalCount, Long pendingCount, Long completedCount, Long rejectedCount,
                              Long cancelledCount, BigDecimal sealAmountTotal, BigDecimal feeIncome,
                              Long minFeeCount, Long rateFeeCount, Long legacyCount) {
    }
}
