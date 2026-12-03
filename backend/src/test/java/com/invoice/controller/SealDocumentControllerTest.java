package com.invoice.controller;

import com.invoice.config.SecurityConfig;
import com.invoice.dto.SealDocumentResponse;
import com.invoice.exception.BusinessException;
import com.invoice.exception.GlobalExceptionHandler;
import com.invoice.security.ApiKeyAuthenticationFilter;
import com.invoice.security.JwtAuthenticationFilter;
import com.invoice.security.JwtUserPrincipal;
import com.invoice.security.RateLimitService;
import com.invoice.service.SealDocumentService;
import com.invoice.service.UserSealQuotaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = SealDocumentController.class,
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE,
                classes = {SecurityConfig.class, JwtAuthenticationFilter.class, ApiKeyAuthenticationFilter.class}
        )
)
@Import({GlobalExceptionHandler.class, SealDocumentControllerTest.TestSecurityConfig.class})
class SealDocumentControllerTest {

    private static final String TECH = "成都宇联山海科技有限公司";

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private SealDocumentService sealDocumentService;

    @MockBean
    private UserSealQuotaService userSealQuotaService;

    @MockBean
    private RateLimitService rateLimitService;

    @BeforeEach
    void setUp() {
        when(rateLimitService.tryAcquire(anyString(), anyInt(), any()))
                .thenReturn(new RateLimitService.RateLimitResult(true, 0));
    }

    private UsernamePasswordAuthenticationToken auth(String role) {
        JwtUserPrincipal principal = new JwtUserPrincipal(10L, "potato_client", role, 1L);
        return new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private SealDocumentResponse techDoc(String status) {
        SealDocumentResponse doc = new SealDocumentResponse();
        doc.setId(501L);
        doc.setUserId(10L);
        doc.setSourceFileName("contract.pdf");
        doc.setSealCompany(TECH);
        doc.setSealAmount(new BigDecimal("800.00"));
        doc.setFeeAmount(new BigDecimal("20.00"));
        doc.setStatus(status);
        return doc;
    }

    @Test
    void webUploadPassesSealCompanyAndReportsActualFee() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "contract.pdf", "application/pdf", "%PDF".getBytes());
        when(sealDocumentService.uploadSourceDocument(eq(10L), any(), eq("800.00"), eq(TECH)))
                .thenReturn(techDoc("PENDING"));

        mockMvc.perform(multipart("/documents/upload").file(file)
                        .param("sealAmount", "800.00")
                        .param("sealCompany", TECH)
                        .with(authentication(auth("USER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("文件上传成功，已扣除服务费 ¥20.00，等待盖章处理"))
                .andExpect(jsonPath("$.data.sealCompany").value(TECH))
                .andExpect(jsonPath("$.data.feeAmount").value(20.00));
    }

    @Test
    void webUploadWithoutSealCompanyReturns40011() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "contract.pdf", "application/pdf", "%PDF".getBytes());
        when(sealDocumentService.uploadSourceDocument(eq(10L), any(), eq("800.00"), isNull()))
                .thenThrow(new BusinessException(HttpStatus.BAD_REQUEST, 40011, "请选择盖章公司"));

        mockMvc.perform(multipart("/documents/upload").file(file)
                        .param("sealAmount", "800.00")
                        .with(authentication(auth("USER"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40011));
    }

    @Test
    void cancelAndRejectMessagesShowActualRefund() throws Exception {
        when(sealDocumentService.cancelDocument(501L, 10L, false)).thenReturn(techDoc("CANCELLED"));
        mockMvc.perform(post("/documents/501/cancel").with(authentication(auth("USER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("申请已撤销，¥20.00 服务费已退回您的盖章钱包"));

        when(sealDocumentService.rejectDocument(eq(501L), eq(10L), eq("缺少授权书"))).thenReturn(techDoc("REJECTED"));
        mockMvc.perform(post("/documents/admin/501/reject")
                        .contentType("application/json")
                        .content("{\"rejectReason\":\"缺少授权书\"}")
                        .with(authentication(auth("ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("已驳回申请，¥20.00 服务费已退回用户盖章钱包"));
    }

    @Test
    void adminListPassesSealCompanyFilter() throws Exception {
        when(sealDocumentService.getAllDocuments("PENDING", null, TECH)).thenReturn(List.of(techDoc("PENDING")));

        mockMvc.perform(get("/documents/admin/all")
                        .param("status", "PENDING")
                        .param("sealCompany", TECH)
                        .with(authentication(auth("INVOICE_CLERK"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].sealCompany").value(TECH));
    }

    @TestConfiguration
    static class TestSecurityConfig {
        @Bean
        SecurityFilterChain testSecurityFilterChain(HttpSecurity http) throws Exception {
            http.csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
            return http.build();
        }
    }
}
