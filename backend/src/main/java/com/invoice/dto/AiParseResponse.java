package com.invoice.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * AI 智能识别发票信息响应 DTO
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiParseResponse {

    /**
     * 识别到的公司名称，未识别到则为 null
     */
    private String companyName;

    /**
     * 识别到的税号，未识别到或个人/无税号则为 null
     */
    private String taxNumber;

    /**
     * 识别到的规格型号，未识别到则为 null
     */
    private String specification;

    /**
     * 识别到的单位，未识别到则为 null
     */
    private String unit;

    /**
     * 识别到的数量（正整数 >= 1），未识别到则为 null
     */
    private Integer quantity;

    /**
     * 识别到的单价（最多 2 位小数 >= 0.01），未识别到则为 null
     */
    private BigDecimal unitPrice;

    /**
     * 识别到的开票金额，未识别到则为 null
     */
    private BigDecimal amount;

    /**
     * 识别到的开票类型（技术服务费 / AI订阅服务费 / 计算服务费 / 研发和技术服务 / 信息系统服务 / AI算力 / 网络技术服务 / 资料打印服务费），未识别或不在白名单内则为 null
     */
    private String invoiceType;

    /**
     * 识别到的发票票种（NORMAL 普票 / VAT_SPECIAL 专票），未识别到则为 null
     */
    private String invoiceCategory;

    /**
     * 识别到的出票主体（DEFAULT 普通公司 / TECH 科技公司），未识别到则为 null
     */
    private String sellerCompany;

    /**
     * 识别到的税率（EXEMPT 免税 或 1%~13%），未识别到则为 null
     */
    private String taxRate;

    /**
     * 识别到的备注，未识别到则为 null
     */
    private String remark;

    /**
     * 置信度：HIGH（公司名称、开票金额核心字段全部识别到）/ LOW（核心字段未识别到）
     * <p>其余辅助字段不强制影响置信度计算。</p>
     */
    private String confidence;

    /**
     * 提示信息，用于告知用户哪些字段未能识别
     */
    private String hint;

    /**
     * 兼容旧版 6 参构造方法
     */
    public AiParseResponse(String companyName, String taxNumber, BigDecimal amount,
                           String invoiceType, String confidence, String hint) {
        this(companyName, taxNumber, null, null, null, null, amount,
                invoiceType, null, null, null, null, confidence, hint);
    }
}
