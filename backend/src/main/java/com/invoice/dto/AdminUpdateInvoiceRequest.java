package com.invoice.dto;

import lombok.Data;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * 管理员修改发票申请信息请求 DTO
 */
@Data
public class AdminUpdateInvoiceRequest {

    @NotBlank(message = "公司名称不能为空")
    @Size(max = 200, message = "公司名称不能超过 200 个字符")
    private String companyName;

    @Size(max = 100, message = "税号不能超过 100 个字符")
    private String taxNumber;

    /**
     * 规格型号（选填）。不传（null）表示保持原值；传空字符串表示清空。
     */
    @Size(max = 100, message = "规格型号不能超过 100 个字符")
    private String specification;

    /**
     * 单位（选填）。不传（null）表示保持原值；传空字符串表示清空。
     */
    @Size(max = 20, message = "单位不能超过 20 个字符")
    private String unit;

    /**
     * 数量（选填，正整数 >= 1）。不传（null）且 clearQuantityAndUnitPrice != true 时保持原值。
     */
    @Min(value = 1, message = "数量必须为大于等于 1 的整数")
    private Integer quantity;

    /**
     * 单价（选填，最多 2 位小数，>= 0.01）。不传（null）且 clearQuantityAndUnitPrice != true 时保持原值。
     */
    @DecimalMin(value = "0.01", message = "单价必须大于等于 0.01")
    @Digits(integer = 10, fraction = 2, message = "单价最多 10 位整数和 2 位小数")
    private BigDecimal unitPrice;

    /**
     * 为 true 时清空数量与单价（置为 null）。
     */
    private Boolean clearQuantityAndUnitPrice;

    @NotNull(message = "开票金额不能为空")
    @DecimalMin(value = "0.01", message = "开票金额必须大于等于 0.01")
    @Digits(integer = 10, fraction = 2, message = "开票金额最多 10 位整数和 2 位小数")
    private BigDecimal amount;

    @NotBlank(message = "开票类型不能为空")
    @Size(max = 100, message = "开票类型不能超过 100 个字符")
    private String invoiceType;

    /**
     * 发票票种：NORMAL-普票（默认），VAT_SPECIAL-专票
     */
    @Size(max = 20, message = "发票票种不能超过 20 个字符")
    private String invoiceCategory = "NORMAL";

    /**
     * 出票主体公司：DEFAULT-普通公司（默认），TECH-科技公司
     */
    @Size(max = 50, message = "出票主体不能超过 50 个字符")
    private String sellerCompany = "DEFAULT";

    /**
     * 税率 / 是否免税：EXEMPT-免税或 1%~13% 整数税率（按出票主体+票种限制，专票不支持免税）。不传（null）表示保持原值。
     */
    @Size(max = 10, message = "税率不能超过 10 个字符")
    private String taxRate;

    @Size(max = 500, message = "备注不能超过 500 个字符")
    private String remark;
}
