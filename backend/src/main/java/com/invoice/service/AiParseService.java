package com.invoice.service;

import com.invoice.dto.AiParseResponse;
import com.invoice.dto.AiVerifyRequest;

import java.math.BigDecimal;

/**
 * AI 发票信息识别服务接口
 * <p>
 * 实现类负责调用具体的大模型 API（DeepSeek / Gemini / 通义千问等），
 * 从自由文本中提取发票关键信息。
 * 当 AI 功能未配置时，使用 {@link StubAiParseService} 作为占位实现。
 * </p>
 */
public interface AiParseService {

    /**
     * 从用户输入的自由文本中识别发票关键信息（第一阶段：提取）
     *
     * @param text 用户粘贴的原始文本（已在 Controller 层做长度校验）
     * @return 识别结果，未识别到的字段为 null
     */
    AiParseResponse parse(String text);

    /**
     * 对初步提取结果进行二次核查（第二阶段：审核）
     *
     * @param request 包含原始文本与第一阶段提取的各字段
     * @return 核查并修正后的识别结果，未识别到的字段为 null
     */
    AiParseResponse verify(AiVerifyRequest request);

    /**
     * 兼容旧版 5 参核查签名
     */
    default AiParseResponse verify(String text, String companyName, String taxNumber, BigDecimal amount, String invoiceType) {
        AiVerifyRequest request = new AiVerifyRequest();
        request.setText(text);
        request.setCompanyName(companyName);
        request.setTaxNumber(taxNumber);
        request.setAmount(amount);
        request.setInvoiceType(invoiceType);
        return verify(request);
    }
}

