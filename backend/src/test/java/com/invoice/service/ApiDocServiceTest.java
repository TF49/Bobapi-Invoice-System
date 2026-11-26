package com.invoice.service;

import com.invoice.dto.AdminAnnouncementResponse;
import com.invoice.dto.AnnouncementSaveRequest;
import com.invoice.dto.ApiDocVersionResponse;
import com.invoice.entity.ApiDocVersion;
import com.invoice.entity.User;
import com.invoice.exception.BusinessException;
import com.invoice.mapper.ApiDocVersionMapper;
import com.invoice.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApiDocServiceTest {

    @Mock
    private ApiDocVersionMapper apiDocVersionMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private AnnouncementService announcementService;

    private ApiDocService service;

    @BeforeEach
    void setUp() {
        service = new ApiDocService(apiDocVersionMapper, userMapper, announcementService);
    }

    private static MockMultipartFile md(String name, String content) {
        return new MockMultipartFile("file", name, "text/markdown", content.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(String text) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void uploadStoresNewCurrentVersionAndPublishesAnnouncement() throws Exception {
        when(apiDocVersionMapper.selectCount(any())).thenReturn(0L);
        User admin = new User();
        admin.setUsername("admin");
        when(userMapper.selectById(1L)).thenReturn(admin);
        AdminAnnouncementResponse created = mock(AdminAnnouncementResponse.class);
        when(created.id()).thenReturn(88L);
        when(announcementService.create(any(), eq(1L))).thenReturn(created);

        // 带 BOM 的 UTF-8 文档：存储时去掉 BOM
        ApiDocVersionResponse response = service.upload(md("OPENAPI.md", "﻿# 接口文档\n新增 sealAmount"),
                " 2026.11.26 ", " 盖章新增 sealAmount 必填 ", true, 1L);

        ArgumentCaptor<ApiDocVersion> captor = ArgumentCaptor.forClass(ApiDocVersion.class);
        var order = inOrder(apiDocVersionMapper);
        order.verify(apiDocVersionMapper).clearCurrent();
        order.verify(apiDocVersionMapper).insert(captor.capture());
        ApiDocVersion saved = captor.getValue();
        assertEquals("2026.11.26", saved.getVersion());
        assertEquals("盖章新增 sealAmount 必填", saved.getSummary());
        assertEquals("# 接口文档\n新增 sealAmount", saved.getContent());
        assertEquals(sha256("# 接口文档\n新增 sealAmount"), saved.getContentSha256());
        assertTrue(saved.getIsCurrent());
        assertEquals("admin", response.uploadedByName());

        ArgumentCaptor<AnnouncementSaveRequest> announcement = ArgumentCaptor.forClass(AnnouncementSaveRequest.class);
        verify(announcementService).create(announcement.capture(), eq(1L));
        assertEquals("接口文档更新：2026.11.26", announcement.getValue().getTitle());
        assertTrue(announcement.getValue().getContent().contains("盖章新增 sealAmount 必填"));
        assertTrue(announcement.getValue().getContent().contains("/api/open/v1/docs/version"));
        verify(announcementService).publish(88L);
    }

    @Test
    void uploadWithoutAnnouncementDoesNotPublish() {
        when(apiDocVersionMapper.selectCount(any())).thenReturn(0L);

        service.upload(md("openapi.md", "# doc"), "v2", "修复示例", false, 1L);

        verify(apiDocVersionMapper).insert(any(ApiDocVersion.class));
        verify(announcementService, never()).create(any(), any());
    }

    @Test
    void rejectsInvalidUploads() {
        assertEquals(40001, assertThrows(BusinessException.class,
                () -> service.upload(md("OPENAPI.md", ""), "v1", "说明", false, 1L)).getCode());
        assertEquals(40007, assertThrows(BusinessException.class,
                () -> service.upload(md("OPENAPI.pdf", "# doc"), "v1", "说明", false, 1L)).getCode());
        assertEquals(40003, assertThrows(BusinessException.class,
                () -> service.upload(md("OPENAPI.md", "# doc"), "", "说明", false, 1L)).getCode());
        assertEquals(40003, assertThrows(BusinessException.class,
                () -> service.upload(md("OPENAPI.md", "# doc"), "v1 新版", "说明", false, 1L)).getCode());
        assertEquals(40003, assertThrows(BusinessException.class,
                () -> service.upload(md("OPENAPI.md", "# doc"), "v1", "  ", false, 1L)).getCode());
        MockMultipartFile gbk = new MockMultipartFile("file", "OPENAPI.md", "text/markdown", new byte[] {(byte) 0xD6, (byte) 0xD0, (byte) 0xFF});
        assertEquals(40003, assertThrows(BusinessException.class,
                () -> service.upload(gbk, "v1", "说明", false, 1L)).getCode());
        MockMultipartFile tooLarge = new MockMultipartFile("file", "OPENAPI.md", "text/markdown", new byte[(int) ApiDocService.MAX_DOC_SIZE + 1]);
        assertEquals(40006, assertThrows(BusinessException.class,
                () -> service.upload(tooLarge, "v1", "说明", false, 1L)).getCode());
        verify(apiDocVersionMapper, never()).insert(any(ApiDocVersion.class));
    }

    @Test
    void rejectsDuplicateVersion() {
        when(apiDocVersionMapper.selectCount(any())).thenReturn(1L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.upload(md("OPENAPI.md", "# doc"), "2026.11.26", "说明", true, 1L));

        assertEquals(40903, ex.getCode());
        verify(apiDocVersionMapper, never()).clearCurrent();
        verify(apiDocVersionMapper, never()).insert(any(ApiDocVersion.class));
    }

    @Test
    void setCurrentRestoresAnOlderVersion() {
        ApiDocVersion old = new ApiDocVersion();
        old.setId(3L);
        old.setVersion("v1");
        old.setIsCurrent(false);
        when(apiDocVersionMapper.selectById(3L)).thenReturn(old);

        ApiDocVersionResponse response = service.setCurrent(3L);

        var order = inOrder(apiDocVersionMapper);
        order.verify(apiDocVersionMapper).clearCurrent();
        order.verify(apiDocVersionMapper).updateById(old);
        assertTrue(response.current());
    }

    @Test
    void requireCurrentFailsWhenNothingPublished() {
        assertEquals(40401, assertThrows(BusinessException.class, () -> service.requireCurrent()).getCode());
    }
}
