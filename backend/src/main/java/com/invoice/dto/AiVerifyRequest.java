package com.invoice.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * AI 发票信息二次核查请求 DTO
 * <p>
 * 携带原始文本与初步提取结果，AI 将对提取结果进行交叉核查并修正。
 * </p>
 */
@Data
public class AiVerifyRequest {

    /**
     * 用户粘贴的原始文本，与初次提取请求保持一致
     */
    @NotBlank(message = "核查文本不能为空")
    @Size(max = 2000, message = "核查文本不能超过 2000 个字符")
    private String text;

    /**
     * 初步提取的公司名称（可为 null）
     */
    private String companyName;

    /**
     * 初步提取的税号（可为 null）
     */
    private String taxNumber;

    /**
     * 初步提取的规格型号（可为 null）
     */
    @Size(max = 100, message = "规格型号不能超过 100 个字符")
    private String specification;

    /**
     * 初步提取的单位（可为 null）
     */
    @Size(max = 20, message = "单位不能超过 20 个字符")
    private String unit;

    /**
     * 初步提取的数量（可为 null）
     */
    @Min(value = 1, message = "数量必须为大于等于 1 的整数")
    private Integer quantity;

    /**
     * 初步提取的单价（可为 null）
     */
    @DecimalMin(value = "0.01", message = "单价不能小于 0.01")
    @DecimalMax(value = "9999999999.99", message = "单价超出有效范围")
    @Digits(integer = 10, fraction = 2, message = "单价最多 10 位整数和 2 位小数")
    private BigDecimal unitPrice;

    /**
     * 初步提取的开票金额（可为 null）
     */
    @DecimalMin(value = "0.01", message = "金额不能小于 0.01")
    @DecimalMax(value = "9999999999.99", message = "金额超出有效范围")
    private BigDecimal amount;

    /**
     * 初步提取的开票类型（可为 null，若有则辅助 AI 核查；必须为允许的类型之一）
     */
    @Size(max = 100, message = "开票类型长度不能超过 100 个字符")
    private String invoiceType;

    /**
     * 初步提取的发票票种（可为 null）
     */
    @Size(max = 20, message = "发票票种不能超过 20 个字符")
    private String invoiceCategory;

    /**
     * 初步提取的出票主体（可为 null）
     */
    @Size(max = 50, message = "出票主体不能超过 50 个字符")
    private String sellerCompany;

    /**
     * 初步提取的税率（可为 null）
     */
    @Size(max = 10, message = "税率不能超过 10 个字符")
    private String taxRate;

    /**
     * 初步提取的备注（可为 null）
     */
    @Size(max = 500, message = "备注不能超过 500 个字符")
    private String remark;
}
