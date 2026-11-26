-- V36: 发票余额改为人民币计价（充值 1:1 到账，开票按「开票金额 × 扣除费率」扣费）
--
-- 改造前：充值按 3% 手续费折算「额度」（充 ¥3 得 100 额度），开票按面额倍数扣额度。
-- 改造后：余额即人民币，充多少到账多少；扣除金额 = 开票金额 × (税率 + 加点)。
--
-- 存量数据统一换算：人民币 = 原额度 × 3%（四舍五入到分）。
-- 换算后每张发票的 deducted_quota 与开票时实际支付的金额一致（= 开票金额 × 当时 fee_rate），
-- 取消 / 红冲时按该金额原样退还；历史发票的 fee_rate 保持开票时的值不变。
-- 升级前务必备份数据库。

-- 1. 用户发票余额
UPDATE user_quota
SET balance         = ROUND(balance * 0.03, 2),
    total_recharged = ROUND(total_recharged * 0.03, 2),
    total_deducted  = ROUND(total_deducted * 0.03, 2);

-- 2. 发票余额流水（余额同步逻辑依赖流水的 balance_after 与累计金额，必须与余额同口径）
UPDATE user_quota_transaction
SET amount         = ROUND(amount * 0.03, 2),
    balance_before = ROUND(balance_before * 0.03, 2),
    balance_after  = ROUND(balance_after * 0.03, 2);

-- 3. 发票实际扣除金额（取消 / 红冲时原样退还）
UPDATE invoice
SET deducted_quota = ROUND(deducted_quota * 0.03, 2)
WHERE deducted_quota <> 0;

-- 4. 发票流转事件中的余额变动
UPDATE invoice_event
SET quota_delta   = CASE WHEN quota_delta IS NULL THEN NULL ELSE ROUND(quota_delta * 0.03, 2) END,
    balance_after = CASE WHEN balance_after IS NULL THEN NULL ELSE ROUND(balance_after * 0.03, 2) END
WHERE quota_delta IS NOT NULL OR balance_after IS NOT NULL;

-- 5. 发票充值申请的到账金额（含待审核申请，审核通过时按此金额入账）；盖章钱包本就 1:1，不处理
UPDATE recharge_request
SET amount = COALESCE(fee_amount, ROUND(amount * 0.03, 2))
WHERE request_type = 'INVOICE';

-- 6. 字段注释同步为人民币口径
ALTER TABLE user_quota
    MODIFY COLUMN `balance` DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '当前余额（元）',
    MODIFY COLUMN `total_recharged` DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '累计充值金额（元）',
    MODIFY COLUMN `total_deducted` DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '累计扣除金额（元）';

ALTER TABLE invoice
    MODIFY COLUMN `fee_rate` DECIMAL(5, 4) NOT NULL DEFAULT 0.0300 COMMENT '扣除费率 = 税率 + 加点（普通普票+3%/专票+4%，科技普票+4%/专票+5%）',
    MODIFY COLUMN `deducted_quota` DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '实际扣除金额（元），取消或红冲时原样退还';

ALTER TABLE recharge_request
    MODIFY COLUMN `amount` DECIMAL(10, 2) NOT NULL COMMENT '实际到账金额（元，发票余额与盖章钱包均 1:1）';
