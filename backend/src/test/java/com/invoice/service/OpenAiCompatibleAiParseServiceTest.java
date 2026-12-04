package com.invoice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.invoice.dto.AiParseResponse;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAiCompatibleAiParseServiceTest {

    private final OpenAiCompatibleAiParseService service =
            new OpenAiCompatibleAiParseService(new ObjectMapper());

    private static String wrapChoiceJson(String contentJson) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        return mapper.writeValueAsString(java.util.Map.of(
                "choices", java.util.List.of(
                        java.util.Map.of("message", java.util.Map.of("content", contentJson))
                )
        ));
    }

    @Test
    void extractsAllExtendedInvoiceFieldsAndReconcilesAmount() throws Exception {
        String aiJson = """
                ```json
                {
                  "companyName": "北京智能科技有限公司",
                  "taxNumber": "91110108MA01TEST99",
                  "specification": "企业标准版",
                  "unit": "套",
                  "quantity": 3,
                  "unitPrice": 250.00,
                  "amount": null,
                  "invoiceType": "AI算力",
                  "invoiceCategory": "专票",
                  "sellerCompany": "科技公司",
                  "taxRate": "3%",
                  "remark": "一期合同款"
                }
                ```
                """;

        AiParseResponse result = service.extractResponseFields(wrapChoiceJson(aiJson));

        assertThat(result.getCompanyName()).isEqualTo("北京智能科技有限公司");
        assertThat(result.getTaxNumber()).isEqualTo("91110108MA01TEST99");
        assertThat(result.getSpecification()).isEqualTo("企业标准版");
        assertThat(result.getUnit()).isEqualTo("套");
        assertThat(result.getQuantity()).isEqualTo(3);
        assertThat(result.getUnitPrice()).isEqualByComparingTo("250.00");
        assertThat(result.getAmount()).isEqualByComparingTo("750.00");
        assertThat(result.getInvoiceType()).isEqualTo("AI算力");
        assertThat(result.getInvoiceCategory()).isEqualTo("VAT_SPECIAL");
        assertThat(result.getSellerCompany()).isEqualTo("TECH");
        assertThat(result.getTaxRate()).isEqualTo("3%");
        assertThat(result.getRemark()).isEqualTo("一期合同款");
        assertThat(result.getConfidence()).isEqualTo("HIGH");
    }

    @Test
    void derivesUnitPriceWhenQuantityAndAmountDivideEvenly() throws Exception {
        String aiJson = """
                {
                  "companyName": "北京测试有限公司",
                  "quantity": 3,
                  "unitPrice": null,
                  "amount": 300.00
                }
                """;

        AiParseResponse result = service.extractResponseFields(wrapChoiceJson(aiJson));

        assertThat(result.getQuantity()).isEqualTo(3);
        assertThat(result.getUnitPrice()).isEqualByComparingTo("100.00");
        assertThat(result.getAmount()).isEqualByComparingTo("300.00");
    }

    @Test
    void filtersInvalidTaxRateAndDisallowedInvoiceTypeAndMismatchedPricing() throws Exception {
        String aiJson = """
                {
                  "companyName": "北京测试有限公司",
                  "quantity": 2,
                  "unitPrice": 100.00,
                  "amount": 250.00,
                  "invoiceType": "非白名单服务费",
                  "invoiceCategory": "VAT_SPECIAL",
                  "sellerCompany": "TECH",
                  "taxRate": "6%"
                }
                """;

        AiParseResponse result = service.extractResponseFields(wrapChoiceJson(aiJson));

        assertThat(result.getQuantity()).isNull();
        assertThat(result.getUnitPrice()).isNull();
        assertThat(result.getAmount()).isEqualByComparingTo("250.00");
        // 不在 Bobapi 白名单内的开票类型应被过滤
        assertThat(result.getInvoiceType()).isNull();
        // 科技公司专票仅支持 1%、3%，6% 应被过滤
        assertThat(result.getTaxRate()).isNull();
    }
}
