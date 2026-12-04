package com.invoice.dto;

import lombok.Data;

/**
 * 批量发票申请单项请求 DTO
 */
@Data
public class BatchInvoiceItemRequest {

    /**
     * 客户端原始行号。网页端批量提交从 1 开始；Excel 导入可传入包含表头偏移的真实行号。
     */
    private Integer rowNumber;

    private String companyName;

    private String taxNumber;

    /**
     * 规格型号（选填）
     */
    private String specification;

    /**
     * 单位（选填）
     */
    private String unit;

    /**
     * 数量（选填，正整数 >= 1；与单价成对填写）
     */
    private String quantity;

    /**
     * 单价（选填，最多 2 位小数，>= 0.01；与数量成对填写）
     */
    private String unitPrice;

    /**
     * 保留客户端的十进制文本，服务层按行校验并转换为 BigDecimal。
     */
    private String amount;

    /**
     * 开票类型
     */
    private String invoiceType;

    /**
     * 发票票种：NORMAL-普票（默认），VAT_SPECIAL-专票
     */
    private String invoiceCategory = "NORMAL";

    /**
     * 出票主体公司：DEFAULT-普通公司（默认），TECH-科技公司
     */
    private String sellerCompany = "DEFAULT";

    /**
     * 税率 / 是否免税：EXEMPT-免税（普票默认）或 1%~13% 整数税率；可选范围按出票主体+票种限制，专票必须选择税率
     */
    private String taxRate;

    /**
     * 备注（可选）
     */
    private String remark;
}
