package com.invoice.service;

import com.invoice.exception.BusinessException;
import com.invoice.mapper.SealDocumentMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SealCompanyTest {

    @Test
    void offersExactlyCultureAndTechCompanies() {
        assertEquals(List.of("成都毗朵文化传播有限公司", "成都宇联山海科技有限公司"), SealCompany.fullNames());
        assertSame(SealCompany.YULIAN_TECH, SealCompany.fromFullName("  成都宇联山海科技有限公司 "));
    }

    @Test
    void rejectsBlankOrUnknownCompanyWith40011() {
        for (String bad : new String[] {null, "", "   ", "四川心境文化科技有限公司", "YULIAN_TECH"}) {
            BusinessException ex = assertThrows(BusinessException.class, () -> SealCompany.fromFullName(bad));
            assertEquals(40011, ex.getCode(), "sealCompany=" + bad);
            assertTrue(ex.getMessage().contains("成都毗朵文化传播有限公司、成都宇联山海科技有限公司"));
        }
    }

    @Test
    void bothCompaniesSwitchToRateAtOneThousand() {
        for (SealCompany company : SealCompany.values()) {
            assertEquals(new BigDecimal("1000"), company.threshold());
            assertTrue(company.isMinimumFee(new BigDecimal("999.99")));
            assertFalse(company.isMinimumFee(new BigDecimal("1000.00")));
            assertEquals(company.minFee(), company.calculateFee(new BigDecimal("1000.00")));
        }
        assertEquals("1%", SealCompany.PIDUO_CULTURE.ratePercentText());
        assertEquals("2%", SealCompany.YULIAN_TECH.ratePercentText());
    }

    /** 仪表盘统计 SQL 里写死了科技公司全称与两档起步价，调价或改名时这里会提醒同步 */
    @Test
    void dashboardMinFeeSqlMatchesCompanyRules() {
        String expected = "(CASE WHEN seal_company = '" + SealCompany.YULIAN_TECH.fullName() + "' THEN "
                + SealCompany.YULIAN_TECH.minFee().stripTrailingZeros().toPlainString() + " ELSE "
                + SealCompany.PIDUO_CULTURE.minFee().stripTrailingZeros().toPlainString() + " END)";
        assertEquals(expected, SealDocumentMapper.MIN_FEE_SQL);
        assertEquals(2, SealCompany.values().length, "新增盖章公司时需同步调整 SealDocumentMapper.MIN_FEE_SQL");
    }
}
