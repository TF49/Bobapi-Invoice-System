package com.invoice.controller;

import com.invoice.config.SecurityConfig;
import com.invoice.entity.ApiDocVersion;
import com.invoice.exception.BusinessException;
import com.invoice.exception.GlobalExceptionHandler;
import com.invoice.security.ApiKeyAuthenticationFilter;
import com.invoice.security.JwtAuthenticationFilter;
import com.invoice.security.JwtUserPrincipal;
import com.invoice.security.RateLimitService;
import com.invoice.service.ApiDocService;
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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = OpenApiDocController.class,
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE,
                classes = {SecurityConfig.class, JwtAuthenticationFilter.class, ApiKeyAuthenticationFilter.class}
        )
)
@Import({GlobalExceptionHandler.class, OpenApiDocControllerTest.TestSecurityConfig.class})
class OpenApiDocControllerTest {

    private static final String SHA = "a".repeat(64);

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private ApiDocService apiDocService;

    @MockBean
    private RateLimitService rateLimitService;

    @BeforeEach
    void setUp() {
        when(rateLimitService.tryAcquire(anyString(), anyInt(), any()))
                .thenReturn(new RateLimitService.RateLimitResult(true, 0));
    }

    private UsernamePasswordAuthenticationToken auth() {
        JwtUserPrincipal principal = new JwtUserPrincipal(10L, "downstream", "USER", 1L);
        return new UsernamePasswordAuthenticationToken(principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    private ApiDocVersion current() {
        ApiDocVersion doc = new ApiDocVersion();
        doc.setId(5L);
        doc.setVersion("2026.11.26");
        doc.setSummary("盖章新增 sealAmount 必填");
        doc.setContent("# 接口文档\n");
        doc.setContentSha256(SHA);
        doc.setFileSize(16);
        doc.setIsCurrent(true);
        doc.setUpdatedAt(LocalDateTime.of(2026, 11, 26, 12, 0));
        return doc;
    }

    @Test
    void returnsCurrentVersionInfo() throws Exception {
        when(apiDocService.requireCurrent()).thenReturn(current());

        mockMvc.perform(get("/open/v1/docs/version").with(authentication(auth())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.version").value("2026.11.26"))
                .andExpect(jsonPath("$.data.summary").value("盖章新增 sealAmount 必填"))
                .andExpect(jsonPath("$.data.contentSha256").value(SHA))
                .andExpect(jsonPath("$.data.downloadPath").value("/api/open/v1/docs/openapi.md"))
                // 只返回版本信息，不返回正文
                .andExpect(jsonPath("$.data.content").doesNotExist());
    }

    @Test
    void returnsMarkdownWithEtagAndVersionHeader() throws Exception {
        when(apiDocService.requireCurrent()).thenReturn(current());

        mockMvc.perform(get("/open/v1/docs/openapi.md").with(authentication(auth())))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"" + SHA + "\""))
                .andExpect(header().string("X-Doc-Version", "2026.11.26"))
                .andExpect(header().string("Content-Type", "text/markdown;charset=UTF-8"))
                .andExpect(content().bytes("# 接口文档\n".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test
    void returnsNotModifiedWhenEtagMatches() throws Exception {
        when(apiDocService.requireCurrent()).thenReturn(current());

        mockMvc.perform(get("/open/v1/docs/openapi.md").header("If-None-Match", "\"" + SHA + "\"").with(authentication(auth())))
                .andExpect(status().isNotModified())
                .andExpect(header().string("X-Doc-Version", "2026.11.26"))
                .andExpect(content().bytes(new byte[0]));

        mockMvc.perform(get("/open/v1/docs/openapi.md").header("If-None-Match", "\"stale\"").with(authentication(auth())))
                .andExpect(status().isOk());
    }

    @Test
    void returnsNotFoundWhenNothingPublished() throws Exception {
        when(apiDocService.requireCurrent()).thenThrow(new BusinessException(HttpStatus.NOT_FOUND, 40401, "接口文档尚未发布"));

        mockMvc.perform(get("/open/v1/docs/version").with(authentication(auth())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40401));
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
