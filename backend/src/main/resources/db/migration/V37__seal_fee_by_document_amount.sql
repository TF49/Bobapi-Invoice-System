-- V37: 盖章服务费改为按文件金额分档计费。
-- 服务费 = max(10 元, 文件金额 × 1%)：文件金额不足 1000 元统一 10 元，1000 元及以上按文件金额的 1%，不设上限。
-- 新增 seal_amount 记录用户填写的文件金额；历史工单为 NULL，服务费保持当时扣除的 10 元不变。
-- 兼容已通过 init.sql 建好该列的数据库。
SET @db_name = DATABASE();

SET @add_seal_amount_sql = IF(
    NOT EXISTS (
        SELECT 1
        FROM information_schema.COLUMNS
        WHERE BINARY TABLE_SCHEMA = BINARY @db_name
          AND BINARY TABLE_NAME = BINARY 'seal_document'
          AND BINARY COLUMN_NAME = BINARY 'seal_amount'
    ),
    'ALTER TABLE `seal_document` ADD COLUMN `seal_amount` DECIMAL(12, 2) DEFAULT NULL COMMENT ''文件金额（元），用户填写；历史记录为空'' AFTER `sealed_file_size`',
    'SELECT 1'
);
PREPARE add_seal_amount_stmt FROM @add_seal_amount_sql;
EXECUTE add_seal_amount_stmt;
DEALLOCATE PREPARE add_seal_amount_stmt;

ALTER TABLE `seal_document`
    MODIFY COLUMN `fee_amount` DECIMAL(10, 2) NOT NULL DEFAULT 10.00
        COMMENT '实际扣除的服务费（元）= max(10, 文件金额 × 1%)，撤销或驳回时原样退还';
