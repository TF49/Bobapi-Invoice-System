-- V39: 盖章申请需选择盖章公司，服务费按所选公司计费（取值见 SealCompany）：
--   成都毗朵文化传播有限公司：max(10 元, 文件金额 × 1%)
--   成都宇联山海科技有限公司：max(20 元, 文件金额 × 2%)
-- 新增 seal_company 存公司全称；历史工单保持 NULL（未指定），服务费保持当时扣除的金额不变。
-- 兼容已通过 init.sql 建好该列的数据库。
SET @db_name = DATABASE();

SET @add_seal_company_sql = IF(
    NOT EXISTS (
        SELECT 1
        FROM information_schema.COLUMNS
        WHERE BINARY TABLE_SCHEMA = BINARY @db_name
          AND BINARY TABLE_NAME = BINARY 'seal_document'
          AND BINARY COLUMN_NAME = BINARY 'seal_company'
    ),
    'ALTER TABLE `seal_document` ADD COLUMN `seal_company` VARCHAR(100) DEFAULT NULL COMMENT ''盖章公司全称（取值见 SealCompany；NULL 表示历史记录未指定）'' AFTER `seal_amount`',
    'SELECT 1'
);
PREPARE add_seal_company_stmt FROM @add_seal_company_sql;
EXECUTE add_seal_company_stmt;
DEALLOCATE PREPARE add_seal_company_stmt;

ALTER TABLE `seal_document`
    MODIFY COLUMN `fee_amount` DECIMAL(10, 2) NOT NULL DEFAULT 10.00
        COMMENT '实际扣除的服务费（元）= max(盖章公司起步价, 文件金额 × 盖章公司费率)，撤销或驳回时原样退还';
