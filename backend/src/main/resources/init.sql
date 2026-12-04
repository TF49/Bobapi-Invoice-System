-- 发票管理系统数据库初始化脚本
-- 已整合 Flyway V1-V33 的最终完整数据库结构，适用于全新安装或彻底重置。
-- 警告：执行本脚本会删除 invoice_system 数据库及其中的全部数据。
-- 推荐部署方式：创建空数据库后直接启动后端，由 Flyway 自动按版本迁移初始化。
-- 如果手工执行本脚本，首次启动后端时需将 SPRING_FLYWAY_BASELINE_VERSION 临时设为 31。

DROP DATABASE IF EXISTS `invoice_system`;

CREATE DATABASE `invoice_system`
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE `invoice_system`;

-- 1. 用户表
CREATE TABLE `user` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '用户ID',
    `username` VARCHAR(50) NOT NULL COMMENT '用户名',
    `password` VARCHAR(255) NOT NULL COMMENT '密码（加密）',
    `role` VARCHAR(20) NOT NULL DEFAULT 'USER' COMMENT '角色：USER-普通用户，ADMIN-管理员，INVOICE_CLERK-开票员',
    `api_key` VARCHAR(64) DEFAULT NULL COMMENT 'OpenAPI 调用密钥',
    `api_key_enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT 'API Key是否启用：1-启用，0-禁用',
    `remark` VARCHAR(255) DEFAULT NULL COMMENT '管理员备注',
    `register_ip` VARCHAR(45) DEFAULT NULL COMMENT '自助注册来源 IP（管理员创建为空）',
    `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '账号状态：1-启用，0-禁用',
    `auth_version` BIGINT NOT NULL DEFAULT 0 COMMENT '认证版本，变更后使旧凭证失效',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted` INT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-未删除，1-已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_username` (`username`),
    UNIQUE KEY `uk_user_api_key` (`api_key`),
    KEY `idx_username` (`username`),
    KEY `idx_role` (`role`),
    KEY `idx_user_admin_state` (`role`, `enabled`, `deleted`),
    KEY `idx_user_register_ip` (`register_ip`)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='用户表';

-- 2. 发票申请批次表
CREATE TABLE `invoice_batch` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '批次ID',
    `user_id` BIGINT NOT NULL COMMENT '用户ID',
    `idempotency_key` VARCHAR(64) NOT NULL COMMENT '批次幂等键',
    `request_hash` CHAR(64) NOT NULL COMMENT '请求内容SHA-256哈希',
    `total_count` INT NOT NULL COMMENT '批次总行数',
    `total_amount` DECIMAL(14, 2) NOT NULL COMMENT '批次总金额',
    `status` VARCHAR(20) NOT NULL DEFAULT 'COMPLETED' COMMENT '批次状态：COMPLETED-已完成',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted` INT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-未删除，1-已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_batch_user_idempotency` (`user_id`, `idempotency_key`),
    KEY `idx_user_created_at` (`user_id`, `created_at`),
    CONSTRAINT `fk_batch_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='发票申请批次表';

-- 3. 发票表
CREATE TABLE `invoice` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '发票ID',
    `company_name` VARCHAR(200) NOT NULL COMMENT '公司名称',
    `tax_number` VARCHAR(100) DEFAULT NULL COMMENT '税号',
    `specification` VARCHAR(100) DEFAULT NULL COMMENT '规格型号（选填）',
    `unit` VARCHAR(20) DEFAULT NULL COMMENT '单位（选填）',
    `quantity` INT DEFAULT NULL COMMENT '数量（选填，正整数 >= 1）',
    `unit_price` DECIMAL(12, 2) DEFAULT NULL COMMENT '单价（选填，最多2位小数，>= 0.01）',
    `amount` DECIMAL(12, 2) NOT NULL COMMENT '开票金额',
    `invoice_type` VARCHAR(100) NOT NULL DEFAULT '技术服务费' COMMENT '开票类型',
    `invoice_category` VARCHAR(20) NOT NULL DEFAULT 'NORMAL' COMMENT '发票票种：NORMAL-增值税普通发票，VAT_SPECIAL-增值税专用发票',
    `remark` VARCHAR(500) DEFAULT NULL COMMENT '备注',
    `out_trade_no` VARCHAR(100) DEFAULT NULL COMMENT '外部商户订单号（用于OpenAPI对接）',
    `status` VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING-待开票，COMPLETED-已开票',
    `is_processed` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '用户已处理标记：0-未处理，1-已处理',
    `file_path` VARCHAR(500) DEFAULT NULL COMMENT '服务端存储文件名',
    `file_name` VARCHAR(255) DEFAULT NULL COMMENT '原始发票文件名',
    `idempotency_key` VARCHAR(64) DEFAULT NULL COMMENT '单条创建请求幂等键；批量申请明细为空',
    `batch_id` BIGINT DEFAULT NULL COMMENT '批次ID（批量申请时关联）',
    `batch_row_number` INT DEFAULT NULL COMMENT '批次内原始行号（用于审计）',
    `seller_company` VARCHAR(50) NOT NULL DEFAULT 'DEFAULT' COMMENT '出票主体公司：DEFAULT-普通公司，TECH-科技公司',
    `tax_rate` VARCHAR(10) NOT NULL DEFAULT 'EXEMPT' COMMENT '税率：EXEMPT-免税（普票默认），或 1%~13% 整数税率',
    `fee_rate` DECIMAL(5, 4) NOT NULL DEFAULT 0.0300 COMMENT '扣除费率 = 税率 + 加点（普通普票+3%/专票+4%，科技普票+4%/专票+5%）',
    `deducted_quota` DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '实际扣除金额（元），取消或红冲时原样退还',
    `submission_type` VARCHAR(20) NOT NULL DEFAULT 'UNKNOWN' COMMENT '提交方式：API-API提交，MANUAL-网页手动提交，UNKNOWN-历史无法确认',
    `is_red_flushed` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否已红冲：0-否，1-是',
    `red_flushed_at` DATETIME DEFAULT NULL COMMENT '红冲时间',
    `red_flush_remark` VARCHAR(500) DEFAULT NULL COMMENT '红冲原因备注',
    `red_flush_operator_id` BIGINT DEFAULT NULL COMMENT '红冲操作人ID',
    `user_id` BIGINT NOT NULL COMMENT '用户ID',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `completed_at` DATETIME DEFAULT NULL COMMENT '实际完成开票时间',
    `deleted` INT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-未删除，1-已删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_invoice_user_idempotency` (`user_id`, `idempotency_key`),
    UNIQUE KEY `uk_invoice_user_out_trade_no` (`user_id`, `out_trade_no`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_status` (`status`),
    KEY `idx_out_trade_no` (`out_trade_no`),
    KEY `idx_created_at` (`created_at`),
    KEY `idx_status_completed_at` (`status`, `completed_at`),
    KEY `idx_batch_id` (`batch_id`),
    KEY `idx_seller_company` (`seller_company`),
    KEY `idx_invoice_red_flush` (`is_red_flushed`),
    KEY `idx_invoice_user_tax_number` (`user_id`, `tax_number`),
    CONSTRAINT `fk_invoice_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='发票表';

-- 4. 用户额度表
CREATE TABLE `user_quota` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '额度记录ID',
    `user_id` BIGINT NOT NULL UNIQUE COMMENT '用户ID',
    `balance` DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '当前余额（元）',
    `total_recharged` DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '累计充值金额（元）',
    `total_deducted` DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '累计扣除金额（元）',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted` INT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-未删除，1-已删除',
    INDEX `idx_user_id` (`user_id`),
    INDEX `idx_balance` (`balance`),
    CONSTRAINT `fk_user_quota_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='用户额度表';

-- 5. 用户额度变更历史表
CREATE TABLE `user_quota_transaction` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '交易ID',
    `user_id` BIGINT NOT NULL COMMENT '用户ID',
    `transaction_type` VARCHAR(20) NOT NULL COMMENT '交易类型：RECHARGE-充值，DEDUCT-扣除，ADJUST-调整',
    `idempotency_key` VARCHAR(64) DEFAULT NULL COMMENT '管理员额度操作幂等键',
    `amount` DECIMAL(12, 2) NOT NULL COMMENT '变更金额（正数表示增加，负数表示减少）',
    `balance_before` DECIMAL(12, 2) NOT NULL COMMENT '变更前余额',
    `balance_after` DECIMAL(12, 2) NOT NULL COMMENT '变更后余额',
    `operator_id` BIGINT DEFAULT NULL COMMENT '操作人ID（管理员操作时记录）',
    `operator_type` VARCHAR(20) DEFAULT NULL COMMENT '操作人类型：ADMIN-管理员，SYSTEM-系统',
    `invoice_id` BIGINT DEFAULT NULL COMMENT '关联的发票ID（扣除类型时记录）',
    `remark` VARCHAR(200) DEFAULT NULL COMMENT '备注说明',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    INDEX `idx_user_id` (`user_id`),
    INDEX `idx_transaction_type` (`transaction_type`),
    INDEX `idx_created_at` (`created_at`),
    INDEX `idx_user_time` (`user_id`, `created_at`),
    UNIQUE KEY `uk_quota_transaction_user_idempotency` (`user_id`, `idempotency_key`),
    CONSTRAINT `fk_quota_transaction_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_quota_transaction_invoice` FOREIGN KEY (`invoice_id`) REFERENCES `invoice` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='用户额度变更历史表';

-- 6. 充值申请表
CREATE TABLE `recharge_request` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '申请ID',
    `user_id` BIGINT NOT NULL COMMENT '用户ID',
    `request_type` VARCHAR(20) NOT NULL DEFAULT 'INVOICE' COMMENT '充值类型：INVOICE-发票额度，SEAL-盖章钱包',
    `fee_amount` DECIMAL(10, 2) DEFAULT NULL COMMENT '用户支付的金额/手续费',
    `amount` DECIMAL(10, 2) NOT NULL COMMENT '实际到账金额（元，发票余额与盖章钱包均 1:1）',
    `idempotency_key` VARCHAR(64) DEFAULT NULL COMMENT '用户创建申请的幂等键',
    `screenshot_url` VARCHAR(512) DEFAULT NULL COMMENT '充值截图URL',
    `status` VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '申请状态：PENDING-待审核，APPROVED-已通过，REJECTED-已拒绝',
    `remark` VARCHAR(500) DEFAULT NULL COMMENT '用户备注',
    `admin_remark` VARCHAR(500) DEFAULT NULL COMMENT '管理员审核备注',
    `reviewed_by` BIGINT DEFAULT NULL COMMENT '审核管理员ID',
    `reviewed_at` DATETIME DEFAULT NULL COMMENT '审核时间',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '申请时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted` INT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记',
    KEY `idx_user_id` (`user_id`),
    KEY `idx_request_type` (`request_type`),
    KEY `idx_status` (`status`),
    KEY `idx_created_at` (`created_at`),
    UNIQUE KEY `uk_recharge_request_user_idempotency` (`user_id`, `idempotency_key`)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='充值申请表';

-- 7. 供应商结算记录表
CREATE TABLE `supplier_settlement` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '结算记录ID',
    `settlement_amount` DECIMAL(12, 2) NOT NULL COMMENT '本次结算金额',
    `seller_company` VARCHAR(20) NOT NULL DEFAULT 'DEFAULT' COMMENT '结算通道-出票主体：DEFAULT-普通公司，TECH-科技公司',
    `invoice_category` VARCHAR(20) NOT NULL DEFAULT 'NORMAL' COMMENT '结算通道-票种：NORMAL-普通发票，VAT_SPECIAL-增值税专用发票',
    `remark` VARCHAR(500) DEFAULT NULL COMMENT '结算备注',
    `operator_id` BIGINT NOT NULL COMMENT '操作人ID（管理员）',
    `operator_name` VARCHAR(100) DEFAULT NULL COMMENT '操作人用户名（冗余存储）',
    `idempotency_key` VARCHAR(64) DEFAULT NULL COMMENT '结算请求幂等键',
    `voided_at` DATETIME DEFAULT NULL COMMENT '作废时间，NULL 表示有效',
    `voided_by` BIGINT DEFAULT NULL COMMENT '作废操作人ID',
    `voided_by_name` VARCHAR(100) DEFAULT NULL COMMENT '作废操作人用户名（冗余存储）',
    `void_reason` VARCHAR(200) DEFAULT NULL COMMENT '作废原因',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '结算时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted` INT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-未删除，1-已删除',
    INDEX `idx_operator_id` (`operator_id`),
    INDEX `idx_created_at` (`created_at`),
    UNIQUE INDEX `uk_settlement_idempotency` (`idempotency_key`),
    CONSTRAINT `fk_supplier_settlement_user` FOREIGN KEY (`operator_id`) REFERENCES `user` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='供应商结算记录表';

-- 8. 用户盖章独立额度表 (10元/次)
CREATE TABLE `user_seal_quota` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '盖章额度ID',
    `user_id` BIGINT NOT NULL UNIQUE COMMENT '用户ID',
    `balance` DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '当前可用盖章额度(元)',
    `total_recharged` DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '累计充值金额(元)',
    `total_deducted` DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '累计扣除金额(元)',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted` INT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-未删除，1-已删除',
    INDEX `idx_user_seal_quota_user` (`user_id`),
    CONSTRAINT `fk_user_seal_quota_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='用户盖章独立额度表';

-- 9. 用户盖章额度变更流水表
CREATE TABLE `user_seal_transaction` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '交易ID',
    `user_id` BIGINT NOT NULL COMMENT '用户ID',
    `transaction_type` VARCHAR(20) NOT NULL COMMENT '交易类型：RECHARGE-充值，DEDUCT-扣除，REFUND-退还，ADJUST-调整',
    `amount` DECIMAL(12, 2) NOT NULL COMMENT '变更金额（正数表示增加，负数表示减少）',
    `balance_before` DECIMAL(12, 2) NOT NULL COMMENT '变更前余额',
    `balance_after` DECIMAL(12, 2) NOT NULL COMMENT '变更后余额',
    `document_id` BIGINT DEFAULT NULL COMMENT '关联盖章文件ID',
    `operator_id` BIGINT DEFAULT NULL COMMENT '操作人ID',
    `operator_type` VARCHAR(20) DEFAULT NULL COMMENT '操作人类型：ADMIN-管理员，SYSTEM-系统，USER-用户',
    `remark` VARCHAR(255) DEFAULT NULL COMMENT '备注说明',
    `idempotency_key` VARCHAR(64) DEFAULT NULL COMMENT '幂等键',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    INDEX `idx_ust_user` (`user_id`),
    INDEX `idx_ust_type` (`transaction_type`),
    INDEX `idx_ust_created` (`created_at`),
    CONSTRAINT `fk_ust_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='用户盖章额度变更流水表';

-- 10. 盖章证明文件记录表
CREATE TABLE `seal_document` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '盖章文件ID',
    `user_id` BIGINT NOT NULL COMMENT '申请用户ID',
    `idempotency_key` VARCHAR(64) DEFAULT NULL COMMENT 'OpenAPI 上传幂等键',
    `source_file_name` VARCHAR(255) NOT NULL COMMENT '原始待盖章文件名',
    `source_file_path` VARCHAR(512) NOT NULL COMMENT '原始文件存储路径',
    `source_file_size` BIGINT NOT NULL DEFAULT 0 COMMENT '原始文件大小(字节)',
    `source_file_sha256` CHAR(64) DEFAULT NULL COMMENT '原始文件内容 SHA-256（小写十六进制）',
    `source_file_ext` VARCHAR(50) DEFAULT NULL COMMENT '原始文件扩展名',
    `sealed_file_name` VARCHAR(255) DEFAULT NULL COMMENT '盖章交付文件名',
    `sealed_file_path` VARCHAR(512) DEFAULT NULL COMMENT '盖章交付文件路径',
    `sealed_file_size` BIGINT DEFAULT 0 COMMENT '盖章交付文件大小(字节)',
    `seal_amount` DECIMAL(12, 2) DEFAULT NULL COMMENT '文件金额（元），用户填写；历史记录为空',
    `seal_company` VARCHAR(100) DEFAULT NULL COMMENT '盖章公司全称（取值见 SealCompany；NULL 表示历史记录未指定）',
    `fee_amount` DECIMAL(10, 2) NOT NULL DEFAULT 10.00 COMMENT '实际扣除的服务费（元）= max(盖章公司起步价, 文件金额 × 盖章公司费率)，撤销或驳回时原样退还',
    `status` VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING-待盖章，COMPLETED-已完成，REJECTED-已驳回，CANCELLED-已取消',
    `reject_reason` VARCHAR(500) DEFAULT NULL COMMENT '驳回原因',
    `operator_id` BIGINT DEFAULT NULL COMMENT '盖章交付操作人ID',
    `is_processed` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '用户标记处理：0-未处理，1-已处理',
    `completed_at` DATETIME DEFAULT NULL COMMENT '盖章完成交付时间',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted` INT NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    INDEX `idx_sd_user` (`user_id`),
    INDEX `idx_sd_status` (`status`),
    INDEX `idx_sd_created` (`created_at`),
    UNIQUE KEY `uk_sd_user_idempotency` (`user_id`, `idempotency_key`),
    CONSTRAINT `fk_sd_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='盖章文件管理表';

-- 系统公告表（弹窗通知）
CREATE TABLE `announcement` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '公告ID',
    `title` VARCHAR(100) NOT NULL COMMENT '公告标题',
    `content` TEXT NOT NULL COMMENT '公告正文（Markdown）',
    `category` VARCHAR(20) NOT NULL DEFAULT 'GENERAL' COMMENT '分类：FEATURE-新功能，MAINTENANCE-系统维护，IMPORTANT-重要通知，GENERAL-一般通知',
    `status` VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT '状态：DRAFT-草稿，PUBLISHED-已发布，OFFLINE-已下线',
    `push_version` INT NOT NULL DEFAULT 0 COMMENT '推送版本：每次发布/重新推送 +1，用户已读版本小于该值时会再次弹窗',
    `published_at` DATETIME NULL COMMENT '最近一次发布或重新推送时间',
    `created_by` BIGINT NOT NULL COMMENT '创建人ID',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted` INT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-未删除，1-已删除',
    INDEX `idx_announcement_status_published` (`status`, `deleted`, `published_at`)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='系统公告表';

-- 公告已读记录表
CREATE TABLE `announcement_read` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '记录ID',
    `announcement_id` BIGINT NOT NULL COMMENT '公告ID',
    `user_id` BIGINT NOT NULL COMMENT '用户ID',
    `read_version` INT NOT NULL COMMENT '已读时公告的推送版本',
    `read_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '已读时间',
    UNIQUE KEY `uk_announcement_read_user` (`announcement_id`, `user_id`),
    INDEX `idx_announcement_read_user` (`user_id`)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='公告已读记录表';

-- 发票流转事件表（税号数据流）
CREATE TABLE `invoice_event` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '事件ID',
    `invoice_id` BIGINT NOT NULL COMMENT '发票ID',
    `user_id` BIGINT NOT NULL COMMENT '发票所属用户ID',
    `event_type` VARCHAR(32) NOT NULL COMMENT '事件类型：SUBMITTED/QUOTA_DEDUCTED/ADMIN_UPDATED/ISSUED/FILE_REPLACED/CANCELLED/RED_FLUSH_APPLIED/RED_FLUSH_CONFIRMED/RED_FLUSH_REJECTED',
    `operator_type` VARCHAR(20) NOT NULL DEFAULT 'SYSTEM' COMMENT '操作方：USER/ADMIN/API/SYSTEM',
    `operator_id` BIGINT NULL COMMENT '操作人ID',
    `quota_delta` DECIMAL(15,2) NULL COMMENT '本事件对该发票额度的影响（负数扣除，正数退还）',
    `balance_after` DECIMAL(15,2) NULL COMMENT '额度变动后用户余额（批量合并扣除时为空）',
    `quota_transaction_id` BIGINT NULL COMMENT '关联额度流水ID',
    `detail` VARCHAR(500) NULL COMMENT '事件说明',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发生时间',
    INDEX `idx_invoice_event_invoice_time` (`invoice_id`, `created_at`),
    INDEX `idx_invoice_event_user` (`user_id`)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='发票流转事件表';

-- 接口文档（OPENAPI.md）版本表
CREATE TABLE `api_doc_version` (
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

-- 默认账号：admin（高强度密码），user / user123
INSERT INTO `user` (`id`, `username`, `password`, `role`) VALUES
    (1, 'admin', '$2b$10$03QLUNY7Yr9xBWJwbugxdONqzssH03qsdhG2XBiG9.RxHQjniRkTG', 'ADMIN'),
    (2, 'user', '$2a$10$8ORsuwbOGeGgarcH2nik8uvA1c8X4ah98zVMgpkkwIg.6PImYIRZ2', 'USER');

-- 初始化默认用户发票开票额度记录
INSERT IGNORE INTO `user_quota` (`user_id`, `balance`, `total_recharged`, `total_deducted`) VALUES
    (1, 0.00, 0.00, 0.00),
    (2, 0.00, 0.00, 0.00);

-- 初始化默认用户盖章独立钱包记录
INSERT IGNORE INTO `user_seal_quota` (`user_id`, `balance`, `total_recharged`, `total_deducted`) VALUES
    (1, 0.00, 0.00, 0.00),
    (2, 0.00, 0.00, 0.00);
