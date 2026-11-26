package com.invoice.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 接口文档（OPENAPI.md）版本
 */
@Data
@TableName("api_doc_version")
public class ApiDocVersion {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 版本号，如 2026.11.26 */
    private String version;

    /** 更新说明 */
    private String summary;

    /** 上传时的文件名 */
    private String fileName;

    /** 文档内容（Markdown） */
    private String content;

    /** 内容 SHA-256，用作 ETag */
    private String contentSha256;

    /** 文档大小（字节） */
    private Integer fileSize;

    /** 是否为当前发布版本 */
    private Boolean isCurrent;

    /** 上传管理员ID */
    private Long uploadedBy;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
