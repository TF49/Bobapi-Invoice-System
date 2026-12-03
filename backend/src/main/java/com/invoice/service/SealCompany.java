package com.invoice.service;

import com.invoice.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.List;

/**
 * 可选的盖章公司及其服务费标准。
 * 服务费 = max(起步价, 文件金额 × 费率)，四舍五入到分，不设上限；两家公司都在文件金额 ¥1,000 处衔接。
 * 前端 frontend/src/utils/sealCompany.ts、SealDocumentMapper 仪表盘统计与 OPENAPI.md 需同步维护。
 */
public enum SealCompany {

    /** 文化传播公司：不足 ¥1,000 收 ¥10，¥1,000 及以上按 1% */
    PIDUO_CULTURE("成都毗朵文化传播有限公司", new BigDecimal("10.00"), new BigDecimal("0.01")),
    /** 科技公司：不足 ¥1,000 收 ¥20，¥1,000 及以上按 2% */
    YULIAN_TECH("成都宇联山海科技有限公司", new BigDecimal("20.00"), new BigDecimal("0.02"));

    /** 盖章公司不合法（未传或不在可选范围内）的错误码 */
    public static final int CODE_INVALID_SEAL_COMPANY = 40011;

    private final String fullName;
    private final BigDecimal minFee;
    private final BigDecimal rate;

    SealCompany(String fullName, BigDecimal minFee, BigDecimal rate) {
        this.fullName = fullName;
        this.minFee = minFee;
        this.rate = rate;
    }

    public String fullName() {
        return fullName;
    }

    public BigDecimal minFee() {
        return minFee;
    }

    public BigDecimal rate() {
        return rate;
    }

    /** 费率的百分比文字，例如「1%」 */
    public String ratePercentText() {
        return rate.movePointRight(2).stripTrailingZeros().toPlainString() + "%";
    }

    /** 全部可选公司全称，按展示顺序 */
    public static List<String> fullNames() {
        return Arrays.stream(values()).map(SealCompany::fullName).toList();
    }

    /**
     * 按全称解析盖章公司（去除首尾空白）；未传或不在可选范围内时抛出 40011
     */
    public static SealCompany fromFullName(String sealCompany) {
        String options = String.join("、", fullNames());
        if (!StringUtils.hasText(sealCompany)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, CODE_INVALID_SEAL_COMPANY,
                    "请选择盖章公司，可选：" + options);
        }
        String trimmed = sealCompany.trim();
        return Arrays.stream(values())
                .filter(company -> company.fullName.equals(trimmed))
                .findFirst()
                .orElseThrow(() -> new BusinessException(HttpStatus.BAD_REQUEST, CODE_INVALID_SEAL_COMPANY,
                        "盖章公司不在可选范围内，可选：" + options));
    }

    /**
     * 服务费 = max(起步价, 文件金额 × 费率)，四舍五入到分；文件金额为空或非正数时按起步价
     */
    public BigDecimal calculateFee(BigDecimal sealAmount) {
        if (sealAmount == null || sealAmount.signum() <= 0) {
            return minFee;
        }
        BigDecimal byRate = sealAmount.multiply(rate).setScale(2, RoundingMode.HALF_UP);
        return byRate.compareTo(minFee) < 0 ? minFee : byRate;
    }

    /** 文件金额按费率计算不足起步价，即按起步价收费 */
    public boolean isMinimumFee(BigDecimal sealAmount) {
        return sealAmount == null || sealAmount.multiply(rate).compareTo(minFee) < 0;
    }

    /** 按费率开始计费的文件金额门槛（两家公司均为 ¥1,000） */
    public BigDecimal threshold() {
        return minFee.divide(rate, 0, RoundingMode.UNNECESSARY);
    }
}
