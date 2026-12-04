-- V40: 发票申请新增「数量」「单价」两个成对选填字段（默认 NULL）
-- 兼容已通过 init.sql 建好该列的数据库。
SET @db_name = DATABASE();

SET @add_quantity_sql = IF(
    NOT EXISTS (
        SELECT 1
        FROM information_schema.COLUMNS
        WHERE BINARY TABLE_SCHEMA = BINARY @db_name
          AND BINARY TABLE_NAME = BINARY 'invoice'
          AND BINARY COLUMN_NAME = BINARY 'quantity'
    ),
    'ALTER TABLE `invoice` ADD COLUMN `quantity` INT DEFAULT NULL COMMENT ''数量（选填，正整数 >= 1）'' AFTER `unit`',
    'SELECT 1'
);
PREPARE add_quantity_stmt FROM @add_quantity_sql;
EXECUTE add_quantity_stmt;
DEALLOCATE PREPARE add_quantity_stmt;

SET @add_unit_price_sql = IF(
    NOT EXISTS (
        SELECT 1
        FROM information_schema.COLUMNS
        WHERE BINARY TABLE_SCHEMA = BINARY @db_name
          AND BINARY TABLE_NAME = BINARY 'invoice'
          AND BINARY COLUMN_NAME = BINARY 'unit_price'
    ),
    'ALTER TABLE `invoice` ADD COLUMN `unit_price` DECIMAL(12, 2) DEFAULT NULL COMMENT ''单价（选填，最多2位小数，>= 0.01）'' AFTER `quantity`',
    'SELECT 1'
);
PREPARE add_unit_price_stmt FROM @add_unit_price_sql;
EXECUTE add_unit_price_stmt;
DEALLOCATE PREPARE add_unit_price_stmt;
