package com.invoice.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.invoice.dto.AiParseResponse;
import com.invoice.dto.AiVerifyRequest;
import com.invoice.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 通用 OpenAI 兼容协议的 AI 发票识别服务实现类
 * <p>
 * 支持 DeepSeek、阿里云通义千问、OpenAI 等标准兼容接口。
 * 当 application.yml 或环境变量中 {@code ai.enabled=true} 时自动启用本类替代 Stub。
 * </p>
 */
@Service
@ConditionalOnProperty(name = "ai.enabled", havingValue = "true")
public class OpenAiCompatibleAiParseService implements AiParseService {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleAiParseService.class);

    private static final BigDecimal MIN_DECIMAL_AMOUNT = new BigDecimal("0.01");
    private static final BigDecimal MAX_DECIMAL_AMOUNT = new BigDecimal("9999999999.99");
    private static final int MAX_SPECIFICATION_LENGTH = 100;
    private static final int MAX_UNIT_LENGTH = 20;
    private static final int MAX_REMARK_LENGTH = 500;

    /** 允许的开票类型白名单（直接引用 InvoiceService 中的权威定义，两处保持同步） */
    private static final java.util.Set<String> ALLOWED_INVOICE_TYPES = InvoiceService.ALLOWED_INVOICE_TYPES;

    /** 支持的 AI 服务商白名单（单一来源，供校验与默认地址/模型解析共用） */
    private static final Set<String> SUPPORTED_PROVIDERS = Set.of("deepseek", "openai", "gemini", "qwen");

    private static final String JSON_SCHEMA_DESCRIPTION = """
            {
              "companyName": "企业/公司完整名称（字符串，若未找到则为 null）",
              "taxNumber": "纳税人识别号/统一社会信用代码（字符串，若为个人、无税号或未找到则为 null）",
              "specification": "规格型号（字符串，不超过 100 字，若未提及则为 null）",
              "unit": "单位（字符串，如 项、次、套、个、台，不超过 20 字，若未提及则为 null）",
              "quantity": 2（数量，正整数 >= 1；若未提及或非正整数则为 null）,
              "unitPrice": 500.00（单价数字，单位元，最多 2 位小数 >= 0.01；若未提及则为 null）,
              "amount": 1000.00（开票总金额数字，单位元，最多 2 位小数 >= 0.01；若仅提及单价和数量可计算单价*数量，若未找到则为 null）,
              "invoiceType": "开票类型（仅限：技术服务费、AI订阅服务费、计算服务费、研发和技术服务、信息系统服务、AI算力、网络技术服务、资料打印服务费之一；若文本中未明确提及任何一种则输出 null）",
              "invoiceCategory": "发票票种：普票/普通发票填 NORMAL，专票/专用发票填 VAT_SPECIAL；若文本未提及则为 null",
              "sellerCompany": "出票主体：普通公司填 DEFAULT，科技公司填 TECH；若文本未提及则为 null",
              "taxRate": "税率：免税填 EXEMPT，整数税率填 1%~13%（如 3%、6%、9%、13%）；若文本未提及则为 null",
              "remark": "备注栏需要注明的文字内容（字符串，不超过 500 字；若文本未明确提及备注信息则为 null）"
            }
            """;

    /** 第一阶段：从原文中提取发票字段 */
    private static final String EXTRACT_SYSTEM_PROMPT = """
            你是一个专业的发票信息提取助手。请从用户提供的发票相关文本中提取关键信息。

            必须严格输出且只输出一个 JSON 对象，不得包含任何 Markdown 标记或多余文字，格式如下：
            """ + JSON_SCHEMA_DESCRIPTION;

    /** 第二阶段：核查初步提取结果并修正 */
    private static final String VERIFY_SYSTEM_PROMPT = """
            你是一个专业的发票信息核查助手。用户已从文本中初步提取了发票信息，请根据原始文本对提取结果进行二次核查，确认准确性或进行修正（注意核对单价×数量与总金额是否一致、税率是否与票种/主体匹配）。

            必须严格输出且只输出一个 JSON 对象，不得包含任何 Markdown 标记或多余文字，格式如下：
            """ + JSON_SCHEMA_DESCRIPTION;

    @Value("${ai.api-key:PLACEHOLDER}")
    private String apiKey;

    @Value("${ai.provider:deepseek}")
    private String provider;

    @Value("${ai.api-url:}")
    private String apiUrl;

    @Value("${ai.model:}")
    private String model;

    @Value("${ai.timeout-seconds:20}")
    private int timeoutSeconds;

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public OpenAiCompatibleAiParseService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    // -------------------------------------------------------------------------
    // 公开接口实现
    // -------------------------------------------------------------------------

    @Override
    public AiParseResponse parse(String text) {
        return callAiAndParse(EXTRACT_SYSTEM_PROMPT, text);
    }

    @Override
    public AiParseResponse verify(AiVerifyRequest request) {
        String userMessage = buildVerifyUserMessage(request);
        return callAiAndParse(VERIFY_SYSTEM_PROMPT, userMessage);
    }

    // -------------------------------------------------------------------------
    // 私有辅助方法
    // -------------------------------------------------------------------------

    /**
     * 构建核查阶段的用户消息（原文 + 初步提取结果）
     */
    private String buildVerifyUserMessage(AiVerifyRequest req) {
        return String.format("""
                        原始文本：
                        %s

                        初步提取结果（请根据原始文本核查以下信息是否准确，如有误请修正）：
                        - 公司名称：%s
                        - 纳税人识别号：%s
                        - 规格型号：%s
                        - 单位：%s
                        - 数量：%s
                        - 单价：%s 元
                        - 开票金额：%s 元
                        - 开票类型：%s
                        - 发票票种：%s
                        - 出票主体：%s
                        - 税率：%s
                        - 备注：%s
                        """,
                req.getText(),
                orUnrecognized(req.getCompanyName()),
                orUnrecognized(req.getTaxNumber()),
                orUnrecognized(req.getSpecification()),
                orUnrecognized(req.getUnit()),
                req.getQuantity() != null ? req.getQuantity().toString() : "未识别",
                req.getUnitPrice() != null ? req.getUnitPrice().toPlainString() : "未识别",
                req.getAmount() != null ? req.getAmount().toPlainString() : "未识别",
                orUnrecognized(req.getInvoiceType()),
                orUnrecognized(req.getInvoiceCategory()),
                orUnrecognized(req.getSellerCompany()),
                orUnrecognized(req.getTaxRate()),
                orUnrecognized(req.getRemark())
        );
    }

    private static String orUnrecognized(String value) {
        return value != null && !value.isBlank() ? value : "未识别";
    }

    /**
     * 通用 AI 调用 + 响应解析入口
     *
     * @param systemPrompt 系统提示词（提取 or 核查）
     * @param userMessage  用户消息
     * @return 解析后的发票字段响应
     */
    private AiParseResponse callAiAndParse(String systemPrompt, String userMessage) {
        if (apiKey == null || apiKey.isBlank() || "PLACEHOLDER".equalsIgnoreCase(apiKey.trim())) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, 50301,
                    "AI 识别服务暂不可用，请联系管理员配置服务");
        }

        try {
            ensureSupportedProvider();
            String resolvedApiUrl = resolveApiUrl();
            String resolvedModel = resolveModel();

            Map<String, Object> requestPayload = new HashMap<>();
            requestPayload.put("model", resolvedModel);
            requestPayload.put("temperature", 0.1);
            requestPayload.put("messages", List.of(
                    Map.of("role", "system", "content", systemPrompt),
                    Map.of("role", "user", "content", userMessage)
            ));

            String requestBodyJson = objectMapper.writeValueAsString(requestPayload);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(resolvedApiUrl))
                    .timeout(Duration.ofSeconds(Math.max(1, Math.min(timeoutSeconds, 120))))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey.trim())
                    .POST(HttpRequest.BodyPublishers.ofString(requestBodyJson))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                log.warn("AI 接口返回非200状态码: provider={}, status={}", provider, response.statusCode());
                throw new BusinessException(HttpStatus.BAD_GATEWAY, 50201,
                        "AI 识别服务暂时不可用，请稍后重试");
            }

            return extractResponseFields(response.body());

        } catch (BusinessException be) {
            throw be;
        } catch (Exception e) {
            log.error("AI 识别发票文本异常: provider={}, exception={}", provider, e.getClass().getSimpleName());
            throw new BusinessException(HttpStatus.BAD_GATEWAY, 50200,
                    "AI 识别服务暂时不可用，请稍后重试");
        }
    }

    /**
     * 从 AI 响应体中提取、校验、清洗发票字段（package-private 便于单元测试直接验证解析逻辑）
     */
    AiParseResponse extractResponseFields(String responseBody) throws Exception {
        JsonNode rootNode = objectMapper.readTree(responseBody);
        JsonNode choices = rootNode.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, 50202, "AI 接口未返回有效内容");
        }

        String content = choices.get(0).path("message").path("content").asText("").trim();
        // 清理可能包含的 markdown 代码块前缀 ```json ... ```
        if (content.startsWith("```")) {
            content = content.replaceAll("^```(?:json)?\\s*", "").replaceAll("\\s*```$", "").trim();
        }

        JsonNode parsedJson = objectMapper.readTree(content);

        String companyName = cleanText(parsedJson, "companyName", 200, false);
        String taxNumber = cleanTaxNumber(parsedJson);
        String specification = cleanText(parsedJson, "specification", MAX_SPECIFICATION_LENGTH, true);
        String unit = cleanText(parsedJson, "unit", MAX_UNIT_LENGTH, true);
        Integer quantity = parsePositiveInteger(parsedJson, "quantity");
        BigDecimal unitPrice = parseDecimalAmount(parsedJson, "unitPrice");
        BigDecimal amount = parseDecimalAmount(parsedJson, "amount");

        // 协调数量、单价、金额三者的一致性，保证回填或直接提交时始终合法
        PricingTuple reconciled = reconcilePricing(quantity, unitPrice, amount);
        quantity = reconciled.quantity();
        unitPrice = reconciled.unitPrice();
        amount = reconciled.amount();

        // 提取并校验 invoiceType（白名单过滤，不在白名单内则返回 null）
        String rawInvoiceType = cleanText(parsedJson, "invoiceType", 100, false);
        String invoiceType = rawInvoiceType != null && ALLOWED_INVOICE_TYPES.contains(rawInvoiceType)
                ? rawInvoiceType : null;

        String invoiceCategory = normalizeInvoiceCategory(cleanText(parsedJson, "invoiceCategory", 50, false));
        String sellerCompany = normalizeSellerCompany(cleanText(parsedJson, "sellerCompany", 50, false));
        String taxRate = normalizeTaxRate(cleanText(parsedJson, "taxRate", 20, false), invoiceCategory, sellerCompany);
        String remark = cleanText(parsedJson, "remark", MAX_REMARK_LENGTH, true);

        // 计算置信度与提示：公司名称与金额为核心必选字段，其余为辅助字段
        boolean hasCompany = companyName != null && !companyName.isBlank();
        boolean hasAmount = amount != null && amount.compareTo(BigDecimal.ZERO) > 0;

        String confidence = (hasCompany && hasAmount) ? "HIGH" : "LOW";
        StringBuilder hint = new StringBuilder();
        if (!hasCompany) hint.append("未识别到公司名称; ");
        if (!hasAmount) hint.append("未识别到有效金额; ");

        return new AiParseResponse(
                companyName,
                taxNumber,
                specification,
                unit,
                quantity,
                unitPrice,
                amount,
                invoiceType,
                invoiceCategory,
                sellerCompany,
                taxRate,
                remark,
                confidence,
                hint.isEmpty() ? null : hint.toString().trim()
        );
    }

    private PricingTuple reconcilePricing(Integer quantity, BigDecimal unitPrice, BigDecimal amount) {
        if (quantity != null && unitPrice != null) {
            BigDecimal product = unitPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.UNNECESSARY);
            if (product.compareTo(MAX_DECIMAL_AMOUNT) > 0) {
                return new PricingTuple(null, null, amount);
            }
            if (amount == null) {
                return new PricingTuple(quantity, unitPrice, product);
            }
            if (amount.compareTo(product) == 0) {
                return new PricingTuple(quantity, unitPrice, amount);
            }
            return new PricingTuple(null, null, amount);
        }

        if (quantity != null && amount != null) {
            BigDecimal qty = BigDecimal.valueOf(quantity);
            BigDecimal quotient = amount.divide(qty, 2, RoundingMode.DOWN);
            if (quotient.compareTo(MIN_DECIMAL_AMOUNT) >= 0
                    && quotient.multiply(qty).compareTo(amount) == 0) {
                return new PricingTuple(quantity, quotient, amount);
            }
            return new PricingTuple(null, null, amount);
        }

        if (unitPrice != null && amount != null) {
            BigDecimal[] divRem = amount.divideAndRemainder(unitPrice);
            if (divRem[1].signum() == 0 && divRem[0].compareTo(BigDecimal.ONE) >= 0) {
                try {
                    int derivedQty = divRem[0].intValueExact();
                    return new PricingTuple(derivedQty, unitPrice, amount);
                } catch (ArithmeticException ignored) {
                }
            }
            return new PricingTuple(null, null, amount);
        }

        return new PricingTuple(null, null, amount);
    }

    private record PricingTuple(Integer quantity, BigDecimal unitPrice, BigDecimal amount) {
    }

    private static String cleanText(JsonNode node, String field, int maxLength, boolean truncate) {
        if (!node.hasNonNull(field)) {
            return null;
        }
        String candidate = node.get(field).asText("").trim();
        if (candidate.isEmpty() || "null".equalsIgnoreCase(candidate)) {
            return null;
        }
        if (candidate.length() > maxLength) {
            return truncate ? candidate.substring(0, maxLength) : null;
        }
        return candidate;
    }

    private static String cleanTaxNumber(JsonNode node) {
        if (!node.hasNonNull("taxNumber")) {
            return null;
        }
        String taxNumber = node.get("taxNumber").asText().trim();
        if (taxNumber.isBlank() || "null".equalsIgnoreCase(taxNumber) || "无".equals(taxNumber)) {
            return null;
        }
        return taxNumber.length() > 100 ? taxNumber.substring(0, 100) : taxNumber;
    }

    private static Integer parsePositiveInteger(JsonNode node, String field) {
        if (!node.hasNonNull(field)) {
            return null;
        }
        try {
            String raw = node.get(field).asText("").trim();
            if (raw.isEmpty() || "null".equalsIgnoreCase(raw)) {
                return null;
            }
            BigDecimal bd = new BigDecimal(raw).stripTrailingZeros();
            if (bd.scale() <= 0 && bd.compareTo(BigDecimal.ONE) >= 0) {
                return bd.intValueExact();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static BigDecimal parseDecimalAmount(JsonNode node, String field) {
        if (!node.hasNonNull(field)) {
            return null;
        }
        try {
            String raw = node.get(field).asText("").trim();
            if (raw.isEmpty() || "null".equalsIgnoreCase(raw)) {
                return null;
            }
            BigDecimal candidate = new BigDecimal(raw);
            if (candidate.compareTo(MIN_DECIMAL_AMOUNT) >= 0
                    && candidate.compareTo(MAX_DECIMAL_AMOUNT) <= 0
                    && candidate.scale() <= 2) {
                return candidate.setScale(2);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static String normalizeInvoiceCategory(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if ("NORMAL".equalsIgnoreCase(trimmed) || "普票".equals(trimmed)
                || "普通发票".equals(trimmed) || "增值税普通发票".equals(trimmed)) {
            return "NORMAL";
        }
        if ("VAT_SPECIAL".equalsIgnoreCase(trimmed) || "专票".equals(trimmed)
                || "专用发票".equals(trimmed) || "增值税专用发票".equals(trimmed)) {
            return "VAT_SPECIAL";
        }
        return null;
    }

    private static String normalizeSellerCompany(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if ("DEFAULT".equalsIgnoreCase(trimmed) || "普通公司".equals(trimmed)
                || "普通主体".equals(trimmed) || "标准公司".equals(trimmed) || "现有公司".equals(trimmed)) {
            return "DEFAULT";
        }
        if ("TECH".equalsIgnoreCase(trimmed) || "科技公司".equals(trimmed) || "科技主体".equals(trimmed)) {
            return "TECH";
        }
        return null;
    }

    private static String normalizeTaxRate(String raw, String invoiceCategory, String sellerCompany) {
        if (raw == null) {
            return null;
        }
        String normalized = InvoiceService.normalizeTaxRateValue(raw);
        if (InvoiceService.validateTaxRateValue(normalized) != null) {
            return null;
        }
        // 当主体与票种均已识别时按实际规则校验组合合法性，防止回填无效税率；仅识别专票时过滤免税
        if (invoiceCategory != null && sellerCompany != null) {
            return InvoiceService.validateTaxRateValue(normalized, sellerCompany, invoiceCategory) == null
                    ? normalized : null;
        }
        if ("VAT_SPECIAL".equals(invoiceCategory) && InvoiceService.DEFAULT_TAX_RATE.equals(normalized)) {
            return null;
        }
        return normalized;
    }

    private String resolveApiUrl() {
        if (apiUrl != null && !apiUrl.isBlank()) {
            return apiUrl.trim();
        }
        return switch (normalizedProvider()) {
            case "deepseek" -> "https://api.deepseek.com/chat/completions";
            case "openai" -> "https://api.openai.com/v1/chat/completions";
            case "qwen" -> "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions";
            case "gemini" -> "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions";
            default -> throw unsupportedProvider();
        };
    }

    private String resolveModel() {
        if (model != null && !model.isBlank()) {
            return model.trim();
        }
        return switch (normalizedProvider()) {
            // 与 application.yml 中 ai.model 的默认值保持一致，避免配置缺省时行为不一致
            case "deepseek" -> "deepseek-v4-flash";
            case "openai" -> "gpt-4o-mini";
            case "gemini" -> "gemini-2.0-flash";
            case "qwen" -> "qwen-plus";
            default -> throw unsupportedProvider();
        };
    }

    private String normalizedProvider() {
        return provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
    }

    private void ensureSupportedProvider() {
        if (!SUPPORTED_PROVIDERS.contains(normalizedProvider())) {
            throw unsupportedProvider();
        }
    }

    private BusinessException unsupportedProvider() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, 50302,
                "AI 识别服务配置不支持当前 provider");
    }
}
