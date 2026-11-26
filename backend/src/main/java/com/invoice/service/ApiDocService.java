package com.invoice.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.invoice.dto.AnnouncementSaveRequest;
import com.invoice.dto.ApiDocVersionResponse;
import com.invoice.entity.ApiDocVersion;
import com.invoice.entity.User;
import com.invoice.exception.BusinessException;
import com.invoice.mapper.ApiDocVersionMapper;
import com.invoice.mapper.UserMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 接口文档（OPENAPI.md）发布：管理员上传新版本，下游在网页查看 / 下载，程序凭 API Key 拉取。
 */
@Service
public class ApiDocService {

    public static final long MAX_DOC_SIZE = 2L * 1024 * 1024;
    private static final int MAX_SUMMARY_LENGTH = 1000;
    private static final Pattern VERSION_PATTERN = Pattern.compile("^[0-9A-Za-z][0-9A-Za-z._-]{0,49}$");
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("md", "markdown");

    private final ApiDocVersionMapper apiDocVersionMapper;
    private final UserMapper userMapper;
    private final AnnouncementService announcementService;

    public ApiDocService(ApiDocVersionMapper apiDocVersionMapper, UserMapper userMapper,
                         AnnouncementService announcementService) {
        this.apiDocVersionMapper = apiDocVersionMapper;
        this.userMapper = userMapper;
        this.announcementService = announcementService;
    }

    /**
     * 上传新版本并设为当前版本；publishAnnouncement=true 时同时发布一条站内公告通知用户
     */
    @Transactional
    public ApiDocVersionResponse upload(MultipartFile file, String version, String summary,
                                        boolean publishAnnouncement, Long operatorId) {
        String normalizedVersion = normalizeVersion(version);
        String normalizedSummary = normalizeSummary(summary);
        String fileName = validateFile(file);
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException exception) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40001, "读取文档失败，请重新上传");
        }
        String content = decodeUtf8(bytes);
        if (!StringUtils.hasText(content)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40001, "文档内容不能为空");
        }
        byte[] normalizedBytes = content.getBytes(StandardCharsets.UTF_8);

        if (apiDocVersionMapper.selectCount(new LambdaQueryWrapper<ApiDocVersion>()
                .eq(ApiDocVersion::getVersion, normalizedVersion)) > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, 40903, "版本号 " + normalizedVersion + " 已存在，请使用新的版本号");
        }

        ApiDocVersion doc = new ApiDocVersion();
        doc.setVersion(normalizedVersion);
        doc.setSummary(normalizedSummary);
        doc.setFileName(fileName);
        doc.setContent(content);
        doc.setContentSha256(sha256Hex(normalizedBytes));
        doc.setFileSize(normalizedBytes.length);
        doc.setIsCurrent(true);
        doc.setUploadedBy(operatorId);

        apiDocVersionMapper.clearCurrent();
        try {
            apiDocVersionMapper.insert(doc);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException(HttpStatus.CONFLICT, 40903, "版本号 " + normalizedVersion + " 已存在，请使用新的版本号");
        }

        if (publishAnnouncement) {
            publishUpdateAnnouncement(doc, operatorId);
        }
        return ApiDocVersionResponse.from(doc, usernameOf(operatorId));
    }

    /** 把某个历史版本恢复为当前版本（用于上传错误时回退） */
    @Transactional
    public ApiDocVersionResponse setCurrent(Long id) {
        ApiDocVersion doc = requireVersion(id);
        apiDocVersionMapper.clearCurrent();
        doc.setIsCurrent(true);
        apiDocVersionMapper.updateById(doc);
        ApiDocVersion refreshed = requireVersion(id);
        return ApiDocVersionResponse.from(refreshed, usernameOf(refreshed.getUploadedBy()));
    }

    /** 当前发布版本（含正文）；尚未上传时返回 null */
    public ApiDocVersion getCurrent() {
        return apiDocVersionMapper.selectOne(new LambdaQueryWrapper<ApiDocVersion>()
                .eq(ApiDocVersion::getIsCurrent, true)
                .orderByDesc(ApiDocVersion::getId)
                .last("LIMIT 1"));
    }

    public ApiDocVersion requireCurrent() {
        ApiDocVersion current = getCurrent();
        if (current == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, 40401, "接口文档尚未发布");
        }
        return current;
    }

    public ApiDocVersion requireVersion(Long id) {
        ApiDocVersion doc = id == null ? null : apiDocVersionMapper.selectById(id);
        if (doc == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, 40401, "文档版本不存在");
        }
        return doc;
    }

    /** 全部版本（不含正文），按上传时间倒序 */
    public List<ApiDocVersionResponse> listVersions() {
        List<ApiDocVersion> versions = apiDocVersionMapper.selectList(new LambdaQueryWrapper<ApiDocVersion>()
                .select(ApiDocVersion::getId, ApiDocVersion::getVersion, ApiDocVersion::getSummary,
                        ApiDocVersion::getFileName, ApiDocVersion::getFileSize, ApiDocVersion::getContentSha256,
                        ApiDocVersion::getIsCurrent, ApiDocVersion::getUploadedBy,
                        ApiDocVersion::getCreatedAt, ApiDocVersion::getUpdatedAt)
                .orderByDesc(ApiDocVersion::getId));
        Map<Long, String> names = usernamesOf(versions.stream().map(ApiDocVersion::getUploadedBy).toList());
        return versions.stream()
                .map(doc -> ApiDocVersionResponse.from(doc, names.get(doc.getUploadedBy())))
                .toList();
    }

    public ApiDocVersionResponse toResponse(ApiDocVersion doc) {
        return ApiDocVersionResponse.from(doc, usernameOf(doc.getUploadedBy()));
    }

    /** 下载文件名，如 OPENAPI-2026.11.26.md */
    public static String downloadFileName(ApiDocVersion doc) {
        return "OPENAPI-" + doc.getVersion() + ".md";
    }

    private void publishUpdateAnnouncement(ApiDocVersion doc, Long operatorId) {
        AnnouncementSaveRequest request = new AnnouncementSaveRequest();
        request.setTitle("接口文档更新：" + doc.getVersion()); // 版本号最长 50，标题不超过 100
        request.setCategory("IMPORTANT");
        request.setContent("""
                接口文档 **OPENAPI.md** 已更新至 **%s**，对接了开放接口的系统请按以下说明检查并升级。

                **更新说明**

                %s

                **获取方式**

                - 网页：「我的余额 → OpenAPI 开发者密钥」中在线查看或下载最新 OPENAPI.md，并可查看历史版本。
                - 程序：携带 `X-API-KEY` 调用 `GET /api/open/v1/docs/version` 检查版本号，变化后调用 `GET /api/open/v1/docs/openapi.md` 拉取全文。
                """.formatted(doc.getVersion(), doc.getSummary()));
        Long announcementId = announcementService.create(request, operatorId).id();
        announcementService.publish(announcementId);
    }

    private String normalizeVersion(String version) {
        String value = version == null ? "" : version.trim();
        if (value.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, "版本号不能为空");
        }
        if (!VERSION_PATTERN.matcher(value).matches()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003,
                    "版本号只能包含字母、数字、点、下划线和中划线，且以字母或数字开头，最长 50 个字符");
        }
        return value;
    }

    private String normalizeSummary(String summary) {
        String value = summary == null ? "" : summary.trim();
        if (value.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, "更新说明不能为空，请写明本次接口变化");
        }
        if (value.length() > MAX_SUMMARY_LENGTH) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, "更新说明不能超过 " + MAX_SUMMARY_LENGTH + " 个字符");
        }
        return value;
    }

    private String validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40001, "请选择要上传的 OPENAPI.md 文件");
        }
        if (file.getSize() > MAX_DOC_SIZE) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40006, "文档不能超过 2MB");
        }
        String name = StringUtils.cleanPath(file.getOriginalFilename() == null ? "" : file.getOriginalFilename());
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        int dot = name.lastIndexOf('.');
        String extension = dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40007, "只支持上传 .md 格式的接口文档");
        }
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    /** 严格按 UTF-8 解码（去掉 BOM），非 UTF-8 文本直接拒绝，避免下游拿到乱码 */
    private static String decodeUtf8(byte[] bytes) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            return text.startsWith("﻿") ? text.substring(1) : text;
        } catch (CharacterCodingException exception) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, "文档必须是 UTF-8 编码的文本文件");
        }
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 不可用", exception);
        }
    }

    private String usernameOf(Long userId) {
        if (userId == null) {
            return null;
        }
        User user = userMapper.selectById(userId);
        return user != null ? user.getUsername() : null;
    }

    private Map<Long, String> usernamesOf(List<Long> userIds) {
        List<Long> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(User::getId, User::getUsername, (a, b) -> a));
    }
}
