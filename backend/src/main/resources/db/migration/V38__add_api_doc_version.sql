-- V38: 接口文档（OPENAPI.md）版本发布。
-- 管理员上传 OPENAPI.md 并填写版本号与更新说明；下游在网页查看 / 下载，程序可凭 API Key 拉取最新版本。
-- 保留全部历史版本，is_current = 1 的记录为当前对外发布的版本（同一时间只有一条）。
CREATE TABLE IF NOT EXISTS `api_doc_version` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '文档版本ID',
    `version` VARCHAR(50) NOT NULL COMMENT '版本号，如 2026.11.26',
    `summary` VARCHAR(1000) NOT NULL COMMENT '更新说明',
    `file_name` VARCHAR(255) NOT NULL COMMENT '上传时的文件名',
    `content` MEDIUMTEXT NOT NULL COMMENT '文档内容（Markdown，UTF-8）',
    `content_sha256` CHAR(64) NOT NULL COMMENT '内容 SHA-256（小写十六进制），用作 ETag',
    `file_size` INT NOT NULL COMMENT '文档大小（字节）',
    `is_current` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否为当前发布版本：1-是，0-否',
    `uploaded_by` BIGINT NOT NULL COMMENT '上传管理员ID',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '上传时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间（含设为当前版本）',
    UNIQUE KEY `uk_api_doc_version` (`version`),
    INDEX `idx_api_doc_current` (`is_current`)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='接口文档版本表';
