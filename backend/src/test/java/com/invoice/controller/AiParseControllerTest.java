package com.invoice.controller;

import com.invoice.dto.AiParseRequest;
import com.invoice.dto.AiParseResponse;
import com.invoice.dto.AiVerifyRequest;
import com.invoice.dto.ApiResponse;
import com.invoice.exception.BusinessException;
import com.invoice.security.JwtUserPrincipal;
import com.invoice.security.RateLimitService;
import com.invoice.service.AiParseService;
import com.invoice.service.StubAiParseService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiParseControllerTest {

    @Test
    void returnsStubResponseWhenAiNotConfigured() {
        AiParseService stubService = new StubAiParseService();
        AiParseController controller = new AiParseController(stubService, new RateLimitService());
        JwtUserPrincipal principal = new JwtUserPrincipal(1L, "testuser", "USER", 0L);

        AiParseRequest request = new AiParseRequest();
        request.setText("公司名称：测试技术服务公司 税号：91110108MA01TEST99 金额：500.00");

        ApiResponse<AiParseResponse> response = controller.parseInvoice(request, principal);
        assertThat(response.getCode()).isEqualTo(200);
        assertThat(response.getData().getCompanyName()).isNull();
        assertThat(response.getData().getConfidence()).isEqualTo("LOW");
        assertThat(response.getData().getHint()).contains("AI 识别服务暂未开通");
    }

    @Test
    void returnsExtractedInvoiceDataSuccessfully() {
        AiParseService mockService = mock(AiParseService.class);
        when(mockService.parse(anyString())).thenReturn(new AiParseResponse(
                "北京科技有限公司",
                "91110108MA01TEST99",
                new BigDecimal("1234.50"),
                "技术服务费",
                "HIGH",
                null
        ));

        AiParseController controller = new AiParseController(mockService, new RateLimitService());
        JwtUserPrincipal principal = new JwtUserPrincipal(1L, "testuser", "USER", 0L);

        AiParseRequest request = new AiParseRequest();
        request.setText("发票抬头：北京科技有限公司，税号：91110108MA01TEST99，开票金额：1234.50元");

        ApiResponse<AiParseResponse> response = controller.parseInvoice(request, principal);
        assertThat(response.getCode()).isEqualTo(200);
        assertThat(response.getData().getCompanyName()).isEqualTo("北京科技有限公司");
        assertThat(response.getData().getTaxNumber()).isEqualTo("91110108MA01TEST99");
        assertThat(response.getData().getAmount()).isEqualByComparingTo("1234.50");
        assertThat(response.getData().getInvoiceType()).isEqualTo("技术服务费");
        assertThat(response.getData().getConfidence()).isEqualTo("HIGH");
    }

    @Test
    void rateLimitsExcessiveAiRequestsPerUser() {
        AiParseService mockService = mock(AiParseService.class);
        when(mockService.parse(anyString())).thenReturn(new AiParseResponse(null, null, null, null, "LOW", null));

        AiParseController controller = new AiParseController(mockService, new RateLimitService());
        JwtUserPrincipal principal = new JwtUserPrincipal(1L, "testuser", "USER", 0L);

        AiParseRequest request = new AiParseRequest();
        request.setText("测试文本");

        for (int i = 0; i < 20; i++) {
            controller.parseInvoice(request, principal);
        }

        assertThatThrownBy(() -> controller.parseInvoice(request, principal))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(42905);
    }

    @Test
    void verifiesInvoiceDataSuccessfully() {
        AiParseService mockService = mock(AiParseService.class);
        when(mockService.verify(any(AiVerifyRequest.class)))
                .thenReturn(new AiParseResponse(
                        "北京科技有限公司（核查）",
                        "91110108MA01TEST99",
                        "标准版",
                        "套",
                        2,
                        new BigDecimal("617.25"),
                        new BigDecimal("1234.50"),
                        "技术服务费",
                        "VAT_SPECIAL",
                        "DEFAULT",
                        "6%",
                        "项目一",
                        "HIGH",
                        null
                ));

        AiParseController controller = new AiParseController(mockService, new RateLimitService());
        JwtUserPrincipal principal = new JwtUserPrincipal(1L, "testuser", "USER", 0L);

        AiVerifyRequest request = new AiVerifyRequest();
        request.setText("发票抬头：北京科技有限公司，税号：91110108MA01TEST99，规格：标准版，单位：套，数量：2，单价：617.25元，开票金额：1234.50元，专票，6%，备注：项目一");
        request.setCompanyName("北京科技有限公司");
        request.setTaxNumber("91110108MA01TEST99");
        request.setSpecification("标准版");
        request.setUnit("套");
        request.setQuantity(2);
        request.setUnitPrice(new BigDecimal("617.25"));
        request.setAmount(new BigDecimal("1234.50"));
        request.setInvoiceType("技术服务费");
        request.setInvoiceCategory("VAT_SPECIAL");
        request.setSellerCompany("DEFAULT");
        request.setTaxRate("6%");
        request.setRemark("项目一");

        ApiResponse<AiParseResponse> response = controller.verifyInvoice(request, principal);
        assertThat(response.getCode()).isEqualTo(200);
        assertThat(response.getData().getCompanyName()).isEqualTo("北京科技有限公司（核查）");
        assertThat(response.getData().getSpecification()).isEqualTo("标准版");
        assertThat(response.getData().getUnit()).isEqualTo("套");
        assertThat(response.getData().getQuantity()).isEqualTo(2);
        assertThat(response.getData().getUnitPrice()).isEqualByComparingTo("617.25");
        assertThat(response.getData().getInvoiceCategory()).isEqualTo("VAT_SPECIAL");
        assertThat(response.getData().getSellerCompany()).isEqualTo("DEFAULT");
        assertThat(response.getData().getTaxRate()).isEqualTo("6%");
        assertThat(response.getData().getRemark()).isEqualTo("项目一");
    }

    @Test
    void stubVerifyPassesThroughExtendedFields() {
        AiParseController controller = new AiParseController(new StubAiParseService(), new RateLimitService());
        JwtUserPrincipal principal = new JwtUserPrincipal(2L, "testuser2", "USER", 0L);

        AiVerifyRequest request = new AiVerifyRequest();
        request.setText("测试原文");
        request.setCompanyName("某公司");
        request.setQuantity(3);
        request.setUnitPrice(new BigDecimal("100.00"));
        request.setAmount(new BigDecimal("300.00"));
        request.setTaxRate("6%");
        request.setRemark("测试备注");

        ApiResponse<AiParseResponse> response = controller.verifyInvoice(request, principal);
        assertThat(response.getData().getQuantity()).isEqualTo(3);
        assertThat(response.getData().getUnitPrice()).isEqualByComparingTo("100.00");
        assertThat(response.getData().getTaxRate()).isEqualTo("6%");
        assertThat(response.getData().getRemark()).isEqualTo("测试备注");
    }
}
