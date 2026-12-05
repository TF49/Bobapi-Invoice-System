package com.invoice.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.invoice.dto.DashboardStats;
import com.invoice.dto.BatchInvoiceItemRequest;
import com.invoice.dto.BatchInvoiceResponse;
import com.invoice.dto.InvoiceResponse;
import com.invoice.dto.OpenInvoiceResponse;
import com.invoice.entity.Invoice;
import com.invoice.entity.InvoiceBatch;
import com.invoice.entity.User;
import com.invoice.exception.BatchValidationException;
import com.invoice.exception.BusinessException;
import com.invoice.mapper.InvoiceBatchMapper;
import com.invoice.mapper.InvoiceMapper;
import com.invoice.mapper.RechargeRequestMapper;
import com.invoice.mapper.UserMapper;
import com.invoice.mapper.UserQuotaMapper;
import com.invoice.service.UserQuotaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InvoiceServiceTest {

    @BeforeAll
    static void initializeMybatisMetadata() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), "test"), Invoice.class);
    }

    @Mock
    private InvoiceMapper invoiceMapper;

    @Mock
    private InvoiceBatchMapper invoiceBatchMapper;

    @Mock
    private UserQuotaService userQuotaService;

    @Mock
    private UserMapper userMapper;

    @Mock
    private UserQuotaMapper userQuotaMapper;

    @Mock
    private RechargeRequestMapper rechargeRequestMapper;

    @Mock
    private SupplierSettlementService supplierSettlementService;

    @TempDir
    Path uploadDirectory;

    private InvoiceService service;

    @BeforeEach
    void setUp() {
        service = new InvoiceService(invoiceMapper, invoiceBatchMapper, userQuotaService, userMapper, userQuotaMapper, rechargeRequestMapper, supplierSettlementService, uploadDirectory.toString());
        service.initializeUploadDirectory();
    }

    @Test
    void returnsExistingInvoiceForTheSameIdempotentRequest() {
        Invoice existing = invoice(1L, 8L, "PENDING");
        existing.setCompanyName("示例公司");
        existing.setTaxNumber("ABCDEFGHIJKLMNO");
        existing.setAmount(new BigDecimal("100.00"));
        existing.setIdempotencyKey("12345678-1234-1234-1234-123456789012");
        when(invoiceMapper.selectOne(any())).thenReturn(existing);

        InvoiceResponse response = service.createInvoice(
                8L,
                existing.getIdempotencyKey(),
                "示例公司",
                "abcdefghijklmno",
                new BigDecimal("100.0"),
                InvoiceService.FIXED_INVOICE_TYPE,
                null
        );

        assertThat(response.id()).isEqualTo(1L);
        verify(invoiceMapper, never()).insert(any(Invoice.class));
    }

    @Test
    void rejectsReusingAnIdempotencyKeyWithDifferentData() {
        Invoice existing = invoice(1L, 8L, "PENDING");
        existing.setCompanyName("原公司");
        existing.setTaxNumber("ABCDEFGHIJKLMNO");
        existing.setAmount(new BigDecimal("100.00"));
        when(invoiceMapper.selectOne(any())).thenReturn(existing);

        assertThatThrownBy(() -> service.createInvoice(
                8L, "12345678-1234-1234-1234-123456789012",
                "另一家公司", "ABCDEFGHIJKLMNO", new BigDecimal("100.00"),
                InvoiceService.FIXED_INVOICE_TYPE, null))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(40902);
    }

    @Test
    void rejectsOverlongInvoiceType() {
        assertThatThrownBy(() -> service.createInvoice(
                8L, "12345678-1234-1234-1234-123456789012",
                "示例公司", "ABCDEFGHIJKLMNO", new BigDecimal("100.00"), "咨".repeat(101), null))
                .isInstanceOf(BusinessException.class)
                .hasMessage("开票类型不能超过 100 个字符");
        verify(invoiceMapper, never()).insert(any(Invoice.class));
    }

    @Test
    void createsInvoiceWithTrimmedCustomInvoiceType() {
        when(invoiceMapper.insert(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice invoice = invocation.getArgument(0);
            invoice.setId(99L);
            return 1;
        });

        InvoiceResponse response = service.createInvoice(
                8L, "12345678-1234-1234-1234-123456789099",
                "示例公司", "ABCDEFGHIJKLMNO", new BigDecimal("100.00"), " 咨询服务费 ", null);

        assertThat(response.invoiceType()).isEqualTo("咨询服务费");
        org.mockito.ArgumentCaptor<Invoice> captor = org.mockito.ArgumentCaptor.forClass(Invoice.class);
        verify(invoiceMapper).insert(captor.capture());
        assertThat(captor.getValue().getInvoiceType()).isEqualTo("咨询服务费");
    }

    @Test
    void createsInvoiceWithAiSubscriptionServiceType() {
        when(invoiceMapper.insert(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(99L);
            return 1;
        });

        InvoiceResponse response = service.createInvoice(
                8L, "12345678-1234-1234-1234-123456789099",
                "示例AI公司", "ABCDEFGHIJKLMNO", new BigDecimal("200.00"),
                "AI订阅服务费", "AI充值"
        );

        assertThat(response.id()).isEqualTo(99L);
        assertThat(response.invoiceType()).isEqualTo("AI订阅服务费");
        assertThat(response.submissionType()).isEqualTo("MANUAL");
        verify(userQuotaService).deductQuota(eq(8L), eq(new BigDecimal("6.00")), eq(99L),
                org.mockito.ArgumentMatchers.contains("普通公司普票，免税 + 3% = 扣除费率 3%"));
    }

    @Test
    void marksOpenApiInvoiceAsApi() {
        when(invoiceMapper.insert(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(150L);
            return 1;
        });

        OpenInvoiceResponse response = service.createOpenInvoice(
                8L, "OUT-150", null, "API公司", "ABCDEFGHIJKLMNO",
                new BigDecimal("150.00"), "", "API申请");

        assertThat(response.submissionType()).isEqualTo("API");
        org.mockito.ArgumentCaptor<Invoice> captor = org.mockito.ArgumentCaptor.forClass(Invoice.class);
        verify(invoiceMapper).insert(captor.capture());
        assertThat(captor.getValue().getInvoiceType()).isEqualTo(InvoiceService.FIXED_INVOICE_TYPE);
        assertThat(captor.getValue().getSubmissionType()).isEqualTo("API");
        verify(userQuotaService).deductQuota(eq(8L), eq(new BigDecimal("4.50")), eq(150L),
                org.mockito.ArgumentMatchers.contains("普通公司普票，免税 + 3% = 扣除费率 3%"));
    }

    @Test
    void createsInvoiceWithComputeServiceType() {
        when(invoiceMapper.insert(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(100L);
            return 1;
        });

        InvoiceResponse response = service.createInvoice(
                8L, "12345678-1234-1234-1234-123456789100",
                "示例算力公司", "ABCDEFGHIJKLMNO", new BigDecimal("300.00"),
                "计算服务费", "算力服务"
        );

        assertThat(response.id()).isEqualTo(100L);
        assertThat(response.invoiceType()).isEqualTo("计算服务费");
        verify(userQuotaService).deductQuota(eq(8L), eq(new BigDecimal("9.00")), eq(100L),
                org.mockito.ArgumentMatchers.contains("普通公司普票，免税 + 3% = 扣除费率 3%"));
    }

    @Test
    void createsInvoiceWithResearchAndTechnicalServiceType() {
        when(invoiceMapper.insert(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(101L);
            return 1;
        });

        InvoiceResponse response = service.createInvoice(
                8L, "12345678-1234-1234-1234-123456789101",
                "示例研发公司", "ABCDEFGHIJKLMNO", new BigDecimal("400.00"),
                "研发和技术服务", "研发服务"
        );

        assertThat(response.id()).isEqualTo(101L);
        assertThat(response.invoiceType()).isEqualTo("研发和技术服务");
        verify(userQuotaService).deductQuota(eq(8L), eq(new BigDecimal("12.00")), eq(101L),
                org.mockito.ArgumentMatchers.contains("普通公司普票，免税 + 3% = 扣除费率 3%"));
    }

    @Test
    void createsInvoiceWithInformationSystemServiceType() {
        when(invoiceMapper.insert(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(102L);
            return 1;
        });

        InvoiceResponse response = service.createInvoice(
                8L, "12345678-1234-1234-1234-123456789102",
                "示例信息系统公司", "ABCDEFGHIJKLMNO", new BigDecimal("500.00"),
                "信息系统服务", "信息系统服务"
        );

        assertThat(response.id()).isEqualTo(102L);
        assertThat(response.invoiceType()).isEqualTo("信息系统服务");
        verify(userQuotaService).deductQuota(eq(8L), eq(new BigDecimal("15.00")), eq(102L),
                org.mockito.ArgumentMatchers.contains("普通公司普票，免税 + 3% = 扣除费率 3%"));
    }

    @Test
    void createsInvoiceWithAiComputingPowerType() {
        when(invoiceMapper.insert(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(103L);
            return 1;
        });

        InvoiceResponse response = service.createInvoice(
                8L, "12345678-1234-1234-1234-123456789103",
                "示例算力公司", "ABCDEFGHIJKLMNO", new BigDecimal("600.00"),
                "AI算力", "AI算力"
        );

        assertThat(response.id()).isEqualTo(103L);
        assertThat(response.invoiceType()).isEqualTo("AI算力");
        verify(userQuotaService).deductQuota(eq(8L), eq(new BigDecimal("18.00")), eq(103L),
                org.mockito.ArgumentMatchers.contains("普通公司普票，免税 + 3% = 扣除费率 3%"));
    }

    @Test
    void createsInvoiceWithNetworkTechnologyServiceType() {
        when(invoiceMapper.insert(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(104L);
            return 1;
        });

        InvoiceResponse response = service.createInvoice(
                8L, "12345678-1234-1234-1234-123456789104",
                "示例网络科技公司", "ABCDEFGHIJKLMNO", new BigDecimal("700.00"),
                "网络技术服务", "网络技术服务"
        );

        assertThat(response.id()).isEqualTo(104L);
        assertThat(response.invoiceType()).isEqualTo("网络技术服务");
        verify(userQuotaService).deductQuota(eq(8L), eq(new BigDecimal("21.00")), eq(104L),
                org.mockito.ArgumentMatchers.contains("普通公司普票，免税 + 3% = 扣除费率 3%"));
    }

    @Test
    void createsInvoiceWithDocumentPrintingServiceType() {
        when(invoiceMapper.insert(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(105L);
            return 1;
        });

        InvoiceResponse response = service.createInvoice(
                8L, "12345678-1234-1234-1234-123456789105",
                "示例文印公司", "ABCDEFGHIJKLMNO", new BigDecimal("600.00"),
                "资料打印服务费", "资料打印服务费"
        );

        assertThat(response.id()).isEqualTo(105L);
        assertThat(response.invoiceType()).isEqualTo("资料打印服务费");
        verify(userQuotaService).deductQuota(eq(8L), eq(new BigDecimal("18.00")), eq(105L),
                org.mockito.ArgumentMatchers.contains("普通公司普票，免税 + 3% = 扣除费率 3%"));
    }

    @Test
    void rejectsDuplicateNormalizedBatchRowsWithTheOriginalRowNumber() {
        List<BatchInvoiceItemRequest> items = List.of(
                batchItem(2, "示例公司", "abcde12345678901", "100"),
                batchItem(5, " 示例公司 ", "ABCDE12345678901", "100.00")
        );

        assertThatThrownBy(() -> service.createInvoicesBatch(
                8L, "batch-1234567890123456", items))
                .isInstanceOfSatisfying(BatchValidationException.class, exception ->
                        assertThat(exception.getErrors()).singleElement().satisfies(error -> {
                            assertThat(error.rowNumber()).isEqualTo(5);
                            assertThat(error.field()).isEqualTo("row");
                            assertThat(error.code()).isEqualTo(42202);
                        }));

        verify(invoiceBatchMapper, never()).insert(any(InvoiceBatch.class));
        verify(invoiceMapper, never()).insertBatch(anyList());
    }

    @Test
    void allowsDuplicateRowsWhenAllowDuplicatesIsTrueAndSupportsRowNumberStartingAtOne() {
        doAnswer(invocation -> {
            InvoiceBatch batch = invocation.getArgument(0);
            batch.setId(52L);
            return null;
        }).when(invoiceBatchMapper).insert(any(InvoiceBatch.class));
        when(invoiceMapper.insertBatch(anyList())).thenReturn(2);

        Invoice first = batchInvoice(104L, 52L, 1, "同一抬头公司", "ABCDE12345678901", "100.00");
        Invoice second = batchInvoice(105L, 52L, 2, "同一抬头公司", "ABCDE12345678901", "100.00");
        when(invoiceMapper.selectByBatchId(52L)).thenReturn(List.of(first, second));

        List<BatchInvoiceItemRequest> items = List.of(
                batchItem(1, "同一抬头公司", "ABCDE12345678901", "100.00"),
                batchItem(2, "同一抬头公司", "ABCDE12345678901", "100.00")
        );

        BatchInvoiceResponse response = service.createInvoicesBatch(
                8L, "batch-allow-duplicates-123", items, "MANUAL", true);

        assertThat(response.getBatchId()).isEqualTo(52L);
        assertThat(response.getItems()).hasSize(2);
        verify(invoiceMapper).insertBatch(anyList());
        verify(userQuotaService).deductBatchQuota(8L, new BigDecimal("6.00"), 52L);
    }

    @Test
    void rollsBackBatchWhenDeductingQuotaFails() {
        doAnswer(invocation -> {
            InvoiceBatch batch = invocation.getArgument(0);
            batch.setId(53L);
            return 1;
        }).when(invoiceBatchMapper).insert(any(InvoiceBatch.class));
        when(invoiceMapper.insertBatch(anyList())).thenReturn(2);
        doThrow(new BusinessException(org.springframework.http.HttpStatus.BAD_REQUEST, 40002, "额度不足"))
                .when(userQuotaService).deductBatchQuota(8L, new BigDecimal("6.00"), 53L);

        List<BatchInvoiceItemRequest> items = List.of(
                batchItem(1, "同一抬头公司", "ABCDE12345678901", "100.00"),
                batchItem(2, "同一抬头公司", "ABCDE12345678901", "100.00")
        );

        assertThatThrownBy(() -> service.createInvoicesBatch(
                8L, "batch-quota-rollback-123", items, "MANUAL", true))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("额度不足");
        verify(invoiceMapper).insertBatch(anyList());
        verify(userQuotaService).deductBatchQuota(8L, new BigDecimal("6.00"), 53L);
    }

    @Test
    void reportsInvalidDecimalTextAsAStructuredRowError() {
        List<BatchInvoiceItemRequest> items = List.of(
                batchItem(3, "示例公司", "ABCDE12345678901", "1e3"),
                batchItem(6, "示例公司", "ABCDE12345678902", "100abc")
        );

        assertThatThrownBy(() -> service.createInvoicesBatch(
                8L, "batch-1234567890123456", items))
                .isInstanceOfSatisfying(BatchValidationException.class, exception -> {
                    assertThat(exception.getErrors()).extracting("rowNumber", "field", "code")
                            .containsExactly(
                                    org.assertj.core.groups.Tuple.tuple(3, "amount", 42202),
                                    org.assertj.core.groups.Tuple.tuple(6, "amount", 42202));
                    assertThat(exception.getErrors()).allMatch(error ->
                            error.message().contains("格式不正确"));
                });
    }

    @Test
    void createsAWholeBatchWithNormalizedValuesAndReturnsInvoiceIds() {
        doAnswer(invocation -> {
            InvoiceBatch batch = invocation.getArgument(0);
            batch.setId(50L);
            return 1;
        }).when(invoiceBatchMapper).insert(any(InvoiceBatch.class));
        when(invoiceMapper.insertBatch(anyList())).thenReturn(2);

        Invoice first = batchInvoice(101L, 50L, 2, "示例公司 A", "ABCDE12345678901", "100.00");
        Invoice second = batchInvoice(102L, 50L, 4, "示例公司 B", "ABCDE12345678902", "20.50");
        when(invoiceMapper.selectByBatchId(50L)).thenReturn(List.of(first, second));

        BatchInvoiceResponse response = service.createInvoicesBatch(
                8L,
                "batch-1234567890123456",
                List.of(
                        batchItem(2, " 示例公司 A ", "abcde12345678901", "100"),
                        batchItem(4, "示例公司 B", "ABCDE12345678902", "20.5")
                ));

        assertThat(response.getBatchId()).isEqualTo(50L);
        assertThat(response.getTotalAmount()).isEqualTo("120.50");
        assertThat(response.getItems()).extracting("rowNumber", "invoiceId")
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(2, 101L),
                        org.assertj.core.groups.Tuple.tuple(4, 102L));

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<Invoice>> captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(invoiceMapper).insertBatch(captor.capture());
        verify(userQuotaService).deductBatchQuota(8L, new BigDecimal("3.62"), 50L);
        assertThat(captor.getValue()).first().satisfies(invoice -> {
            assertThat(invoice.getCompanyName()).isEqualTo("示例公司 A");
            assertThat(invoice.getTaxNumber()).isEqualTo("ABCDE12345678901");
            assertThat(invoice.getAmount()).isEqualByComparingTo("100.00");
            assertThat(invoice.getStatus()).isEqualTo("PENDING");
            assertThat(invoice.getSubmissionType()).isEqualTo("MANUAL");
            assertThat(invoice.getIdempotencyKey()).isNull();
        });
    }

    @Test
    void marksOpenApiBatchInvoicesAsApi() {
        doAnswer(invocation -> {
            InvoiceBatch batch = invocation.getArgument(0);
            batch.setId(51L);
            return 1;
        }).when(invoiceBatchMapper).insert(any(InvoiceBatch.class));
        when(invoiceMapper.insertBatch(anyList())).thenReturn(1);
        Invoice apiInvoice = batchInvoice(103L, 51L, 2, "API公司", "ABCDE12345678903", "50.00");
        when(invoiceMapper.selectByBatchId(51L)).thenReturn(List.of(apiInvoice));

        service.createInvoicesBatch(
                8L,
                "open_batch_1234567890123456",
                List.of(batchItem(2, "API公司", "ABCDE12345678903", "50.00")),
                "API");

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<Invoice>> captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(invoiceMapper).insertBatch(captor.capture());
        assertThat(captor.getValue()).singleElement().satisfies(invoice ->
                assertThat(invoice.getSubmissionType()).isEqualTo("API"));
    }

    @Test
    void validatesFileSignatureAndCompletesAPendingInvoice() throws Exception {
        Invoice pending = invoice(2L, 8L, "PENDING");
        Invoice completed = invoice(2L, 8L, "COMPLETED");
        completed.setFileName("发票.png");
        when(invoiceMapper.selectById(2L)).thenReturn(pending).thenAnswer(ignored -> {
            try (var files = Files.list(uploadDirectory)) {
                completed.setFilePath(files.findFirst().orElseThrow().getFileName().toString());
            }
            return completed;
        });
        when(invoiceMapper.update(isNull(), org.mockito.ArgumentMatchers.<Wrapper<Invoice>>any())).thenReturn(1);
        MockMultipartFile file = new MockMultipartFile(
                "file", "发票.png", "image/png", imageBytes("png", 2, 2));

        InvoiceResponse response = service.uploadInvoiceFile(2L, file);

        assertThat(response.downloadable()).isTrue();
        try (var files = Files.list(uploadDirectory)) {
            assertThat(files.count()).isEqualTo(1);
        }
    }

    @Test
    void assemblesDashboardStatsFromTheThreeAggregateQueries() {
        when(invoiceMapper.selectOverallStat()).thenReturn(new InvoiceMapper.OverallStat(
                3L, 1L, 2L, new BigDecimal("2300.75"), new BigDecimal("500.00")));
        when(invoiceMapper.selectUserInvoiceStats()).thenReturn(List.of(
                new InvoiceMapper.UserInvoiceStat(
                        8L, "user", 2L, 1L, new BigDecimal("2300.75"))));
        when(invoiceMapper.selectAllTimelineStats()).thenReturn(List.of(
                new InvoiceMapper.TimelineStatWithUser(
                        8L, LocalDate.of(2026, 8, 19), 2L, new BigDecimal("2300.75"))));
        when(invoiceMapper.selectInvoiceTypeStats()).thenReturn(List.of(
                new InvoiceMapper.InvoiceTypeStat("技术服务费", 2L, new BigDecimal("2000.00"))));
        when(invoiceMapper.selectTopCompanyStats()).thenReturn(List.of(
                new InvoiceMapper.CompanyStat("示例科技公司", 2L, new BigDecimal("2000.00"))));
        when(invoiceMapper.selectHourDistributionStats()).thenReturn(List.of(
                new InvoiceMapper.HourStat(10, 3L)));
        when(invoiceMapper.selectDailyTrendStats()).thenReturn(List.of(
                new InvoiceMapper.DailyTrendStat(LocalDate.of(2026, 8, 19), 2L, new BigDecimal("2300.75"), 3L, 1L, 0L)));
        when(invoiceMapper.selectAmountRangeSummary()).thenReturn(
                new InvoiceMapper.AmountRangeSummary(
                        1L, new BigDecimal("300.00"),
                        2L, new BigDecimal("2000.75"),
                        0L, BigDecimal.ZERO,
                        0L, BigDecimal.ZERO,
                        0L, BigDecimal.ZERO));
        when(userQuotaMapper.selectQuotaPoolSummary()).thenReturn(
                new UserQuotaMapper.QuotaPoolSummary(new BigDecimal("10000.00"), new BigDecimal("15000.00"), new BigDecimal("5000.00")));
        when(rechargeRequestMapper.countPendingRequests()).thenReturn(1L);
        when(supplierSettlementService.getTotalSettledAmount()).thenReturn(new BigDecimal("500.00"));

        DashboardStats stats = service.getDashboardStats();

        assertThat(stats.totalInvoices()).isEqualTo(3L);
        assertThat(stats.pendingInvoices()).isEqualTo(1L);
        assertThat(stats.completedInvoices()).isEqualTo(2L);
        assertThat(stats.totalAmount()).isEqualByComparingTo("2300.75");
        assertThat(stats.pendingAmount()).isEqualByComparingTo("500.00");
        assertThat(stats.totalSettledAmount()).isEqualByComparingTo("500.00");
        assertThat(stats.unsettledAmount()).isEqualByComparingTo("1800.75");
        assertThat(stats.userStats()).singleElement().satisfies(user -> {
            assertThat(user.username()).isEqualTo("user");
            assertThat(user.timeline()).singleElement().satisfies(point -> {
                assertThat(point.date()).isEqualTo(LocalDate.of(2026, 8, 19));
                assertThat(point.count()).isEqualTo(2L);
            });
        });
        assertThat(stats.typeStats()).singleElement().satisfies(t -> {
            assertThat(t.invoiceType()).isEqualTo("技术服务费");
            assertThat(t.count()).isEqualTo(2L);
        });
        assertThat(stats.companyTopStats()).singleElement().satisfies(c -> {
            assertThat(c.companyName()).isEqualTo("示例科技公司");
        });
        assertThat(stats.hourDistribution()).hasSize(24);
        assertThat(stats.amountRangeStats()).hasSize(5);
        assertThat(stats.amountRangeStats().get(0).count()).isEqualTo(1L);
        assertThat(stats.amountRangeStats().get(0).amount()).isEqualByComparingTo("300.00");
        assertThat(stats.amountRangeStats().get(1).count()).isEqualTo(2L);
        assertThat(stats.amountRangeStats().get(1).amount()).isEqualByComparingTo("2000.75");
        assertThat(stats.quotaPoolStats().pendingRechargeCount()).isEqualTo(1L);
        assertThat(stats.quotaPoolStats().totalBalance()).isEqualByComparingTo("10000.00");
        assertThat(stats.channelStats()).isNotNull();
        assertThat(stats.categoryStats()).isNotNull();
        assertThat(stats.redFlushStats()).isNotNull();
        assertThat(stats.fulfillmentStats()).isNotNull();
        assertThat(stats.fundFlowStats()).isNotNull();
        assertThat(stats.settlementTrends()).isNotEmpty();
        assertThat(stats.sellerCategoryStats()).hasSize(4);
        assertThat(stats.sellerCategoryStats()).extracting(com.invoice.dto.DashboardStats.SellerCategoryStat::key)
                .containsExactly("default_normal", "default_special", "tech_normal", "tech_special");
    }

    @Test
    void dashboardStats_ReturnsNegativeUnsettledAmountWhenSettledExceedsInvoiced() {
        when(invoiceMapper.selectOverallStat()).thenReturn(new InvoiceMapper.OverallStat(
                1L, 0L, 1L, new BigDecimal("1000.00"), BigDecimal.ZERO));
        when(supplierSettlementService.getTotalSettledAmount()).thenReturn(new BigDecimal("1500.00"));
        when(invoiceMapper.selectUserInvoiceStats()).thenReturn(List.of());
        when(invoiceMapper.selectAllTimelineStats()).thenReturn(List.of());
        when(invoiceMapper.selectInvoiceTypeStats()).thenReturn(List.of());
        when(invoiceMapper.selectTopCompanyStats()).thenReturn(List.of());
        when(invoiceMapper.selectHourDistributionStats()).thenReturn(List.of());
        when(invoiceMapper.selectDailyTrendStats()).thenReturn(List.of());
        when(invoiceMapper.selectAmountRangeSummary()).thenReturn(
                new InvoiceMapper.AmountRangeSummary(
                        0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO,
                        0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO));
        when(userQuotaMapper.selectQuotaPoolSummary()).thenReturn(
                new UserQuotaMapper.QuotaPoolSummary(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
        when(rechargeRequestMapper.countPendingRequests()).thenReturn(0L);

        DashboardStats stats = service.getDashboardStats();

        assertThat(stats.totalAmount()).isEqualByComparingTo("1000.00");
        assertThat(stats.totalSettledAmount()).isEqualByComparingTo("1500.00");
        assertThat(stats.unsettledAmount()).isEqualByComparingTo("-500.00");
    }

    @Test
    void dashboardStats_BuildsTaxRateBreakdownSealStatsAndFeeIncome() {
        when(invoiceMapper.selectOverallStat()).thenReturn(new InvoiceMapper.OverallStat(
                3L, 0L, 3L, new BigDecimal("1100.00"), BigDecimal.ZERO));
        // 四大通道：普通普票 ¥1000 扣 ¥90（6% + 3%）；科技专票 ¥100 扣 ¥6（1% + 5%）
        when(invoiceMapper.selectSellerCategorySummary()).thenReturn(new InvoiceMapper.SellerCategorySummary(
                new BigDecimal("1000.00"), 2L, new BigDecimal("90.00"),
                BigDecimal.ZERO, 0L, BigDecimal.ZERO,
                BigDecimal.ZERO, 0L, BigDecimal.ZERO,
                new BigDecimal("100.00"), 1L, new BigDecimal("6.00")));
        when(invoiceMapper.selectTaxRateBreakdown()).thenReturn(List.of(
                new InvoiceMapper.TaxRateBreakdownRow("TECH", "VAT_SPECIAL", "1%", 1L, new BigDecimal("100.00"), new BigDecimal("6.00")),
                new InvoiceMapper.TaxRateBreakdownRow("DEFAULT", "NORMAL", "6%", 1L, new BigDecimal("600.00"), new BigDecimal("54.00")),
                new InvoiceMapper.TaxRateBreakdownRow("DEFAULT", "NORMAL", "EXEMPT", 1L, new BigDecimal("400.00"), new BigDecimal("12.00"))));
        com.invoice.mapper.SealDocumentMapper sealDocumentMapper = org.mockito.Mockito.mock(com.invoice.mapper.SealDocumentMapper.class);
        when(sealDocumentMapper.selectSealServiceSummary()).thenReturn(new com.invoice.mapper.SealDocumentMapper.SealServiceSummary(
                5L, 1L, 2L, 1L, 1L, new BigDecimal("5800.00"), new BigDecimal("70.00"), 2L, 1L, 1L));
        service.setSealDocumentMapper(sealDocumentMapper);
        when(invoiceMapper.selectUserInvoiceStats()).thenReturn(List.of());
        when(invoiceMapper.selectAllTimelineStats()).thenReturn(List.of());
        when(invoiceMapper.selectInvoiceTypeStats()).thenReturn(List.of());
        when(invoiceMapper.selectTopCompanyStats()).thenReturn(List.of());
        when(invoiceMapper.selectHourDistributionStats()).thenReturn(List.of());
        when(invoiceMapper.selectDailyTrendStats()).thenReturn(List.of());
        when(invoiceMapper.selectAmountRangeSummary()).thenReturn(
                new InvoiceMapper.AmountRangeSummary(
                        0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO,
                        0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO));
        when(userQuotaMapper.selectQuotaPoolSummary()).thenReturn(
                new UserQuotaMapper.QuotaPoolSummary(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
        when(rechargeRequestMapper.countPendingRequests()).thenReturn(0L);

        DashboardStats stats = service.getDashboardStats();

        // 税率分布：按主体、票种排序，免税排在税率之前，平均扣除费率 = 扣款 ÷ 票面
        assertThat(stats.taxRateStats()).extracting(DashboardStats.TaxRateStat::sellerCompany, DashboardStats.TaxRateStat::taxRate)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("DEFAULT", "EXEMPT"),
                        org.assertj.core.groups.Tuple.tuple("DEFAULT", "6%"),
                        org.assertj.core.groups.Tuple.tuple("TECH", "1%"));
        assertThat(stats.taxRateStats().get(1).avgFeeRate()).isEqualByComparingTo("0.09");
        assertThat(stats.taxRateStats().get(2).avgFeeRate()).isEqualByComparingTo("0.06");

        // 盖章业务
        assertThat(stats.sealServiceStats().feeIncome()).isEqualByComparingTo("70.00");
        assertThat(stats.sealServiceStats().minFeeCount()).isEqualTo(2L);
        assertThat(stats.sealServiceStats().rateFeeCount()).isEqualTo(1L);

        // 扣费收入汇总：开票扣费 96 = 90 + 6；综合扣除费率 96 / 1100 = 8.73%；合计含盖章服务费 70
        assertThat(stats.feeIncomeStats().invoiceFeeIncome()).isEqualByComparingTo("96.00");
        assertThat(stats.feeIncomeStats().invoiceAmount()).isEqualByComparingTo("1100.00");
        assertThat(stats.feeIncomeStats().invoiceCount()).isEqualTo(3L);
        assertThat(stats.feeIncomeStats().effectiveFeeRate()).isEqualByComparingTo("0.0873");
        assertThat(stats.feeIncomeStats().sealFeeIncome()).isEqualByComparingTo("70.00");
        assertThat(stats.feeIncomeStats().totalIncome()).isEqualByComparingTo("166.00");
    }

    @Test
    void dashboardStats_ComputesSettledAndUnsettledPerSellerChannel() {
        when(invoiceMapper.selectOverallStat()).thenReturn(new InvoiceMapper.OverallStat(
                3L, 0L, 3L, new BigDecimal("1600.00"), BigDecimal.ZERO));
        when(supplierSettlementService.getTotalSettledAmount()).thenReturn(new BigDecimal("1300.00"));
        when(supplierSettlementService.getSettledAmountByChannel()).thenReturn(java.util.Map.of(
                "DEFAULT:NORMAL", new BigDecimal("800.00"),
                "TECH:VAT_SPECIAL", new BigDecimal("500.00")));
        when(invoiceMapper.selectSellerCategorySummary()).thenReturn(new InvoiceMapper.SellerCategorySummary(
                new BigDecimal("1000.00"), 1L, new BigDecimal("1000.00"),
                new BigDecimal("400.00"), 1L, new BigDecimal("1200.00"),
                BigDecimal.ZERO, 0L, BigDecimal.ZERO,
                new BigDecimal("200.00"), 1L, new BigDecimal("666.67")));
        when(invoiceMapper.selectUserInvoiceStats()).thenReturn(List.of());
        when(invoiceMapper.selectAllTimelineStats()).thenReturn(List.of());
        when(invoiceMapper.selectInvoiceTypeStats()).thenReturn(List.of());
        when(invoiceMapper.selectTopCompanyStats()).thenReturn(List.of());
        when(invoiceMapper.selectHourDistributionStats()).thenReturn(List.of());
        when(invoiceMapper.selectDailyTrendStats()).thenReturn(List.of());
        when(invoiceMapper.selectAmountRangeSummary()).thenReturn(
                new InvoiceMapper.AmountRangeSummary(
                        0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO,
                        0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO));
        when(userQuotaMapper.selectQuotaPoolSummary()).thenReturn(
                new UserQuotaMapper.QuotaPoolSummary(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
        when(rechargeRequestMapper.countPendingRequests()).thenReturn(0L);

        DashboardStats stats = service.getDashboardStats();

        assertThat(stats.sellerCategoryStats()).hasSize(4);
        var byKey = stats.sellerCategoryStats().stream()
                .collect(java.util.stream.Collectors.toMap(DashboardStats.SellerCategoryStat::key, s -> s));
        assertThat(byKey.get("default_normal").settledAmount()).isEqualByComparingTo("800.00");
        assertThat(byKey.get("default_normal").unsettledAmount()).isEqualByComparingTo("200.00");
        assertThat(byKey.get("default_special").settledAmount()).isEqualByComparingTo("0");
        assertThat(byKey.get("default_special").unsettledAmount()).isEqualByComparingTo("400.00");
        assertThat(byKey.get("tech_normal").unsettledAmount()).isEqualByComparingTo("0");
        // 通道预结超出已开：未结为负数，且不会被其他通道抵扣
        assertThat(byKey.get("tech_special").settledAmount()).isEqualByComparingTo("500.00");
        assertThat(byKey.get("tech_special").unsettledAmount()).isEqualByComparingTo("-300.00");
        // 总未结 = 各通道未结之和
        assertThat(stats.unsettledAmount()).isEqualByComparingTo("300.00");
    }

    @Test
    void dashboardStats_SettlementTrendRollsBalancePerChannelWithoutCrossOffset() {
        String thisMonth = java.time.YearMonth.now().toString();
        String lastMonth = java.time.YearMonth.now().minusMonths(1).toString();
        when(invoiceMapper.selectOverallStat()).thenReturn(new InvoiceMapper.OverallStat(
                3L, 0L, 3L, new BigDecimal("1600.00"), BigDecimal.ZERO));
        when(supplierSettlementService.getTotalSettledAmount()).thenReturn(new BigDecimal("1300.00"));
        when(supplierSettlementService.getSettledAmountByChannel()).thenReturn(java.util.Map.of(
                "DEFAULT:NORMAL", new BigDecimal("800.00"),
                "TECH:VAT_SPECIAL", new BigDecimal("500.00")));
        when(invoiceMapper.selectSellerCategorySummary()).thenReturn(new InvoiceMapper.SellerCategorySummary(
                new BigDecimal("1000.00"), 1L, new BigDecimal("1000.00"),
                new BigDecimal("400.00"), 1L, new BigDecimal("1200.00"),
                BigDecimal.ZERO, 0L, BigDecimal.ZERO,
                new BigDecimal("200.00"), 1L, new BigDecimal("666.67")));
        // 本月：普通公司普票开 100，科技公司专票开 50（小写/空格也应归一）
        when(invoiceMapper.selectRecentMonthlyInvoicedByChannel()).thenReturn(List.of(
                new InvoiceMapper.MonthlyChannelAmountStat(thisMonth, "DEFAULT", "NORMAL", new BigDecimal("100.00")),
                new InvoiceMapper.MonthlyChannelAmountStat(thisMonth, " tech ", "vat_special", new BigDecimal("50.00"))));
        when(invoiceMapper.selectUserInvoiceStats()).thenReturn(List.of());
        when(invoiceMapper.selectAllTimelineStats()).thenReturn(List.of());
        when(invoiceMapper.selectInvoiceTypeStats()).thenReturn(List.of());
        when(invoiceMapper.selectTopCompanyStats()).thenReturn(List.of());
        when(invoiceMapper.selectHourDistributionStats()).thenReturn(List.of());
        when(invoiceMapper.selectDailyTrendStats()).thenReturn(List.of());
        when(invoiceMapper.selectAmountRangeSummary()).thenReturn(
                new InvoiceMapper.AmountRangeSummary(
                        0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO,
                        0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO));
        when(userQuotaMapper.selectQuotaPoolSummary()).thenReturn(
                new UserQuotaMapper.QuotaPoolSummary(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
        when(rechargeRequestMapper.countPendingRequests()).thenReturn(0L);

        DashboardStats stats = service.getDashboardStats();

        var trends = stats.settlementTrends();
        assertThat(trends).hasSizeGreaterThanOrEqualTo(6);
        var current = trends.get(trends.size() - 1);
        assertThat(current.month()).isEqualTo(thisMonth);
        assertThat(current.invoicedAmount()).isEqualByComparingTo("150.00");
        // 月末余额与通道卡片一致：普票 200 + 专票 400 待付，科技专票预结 300，不互相抵扣
        assertThat(current.payableBalance()).isEqualByComparingTo("600.00");
        assertThat(current.preSettledBalance()).isEqualByComparingTo("300.00");
        assertThat(current.unsettledBalance()).isEqualByComparingTo("300.00");
        // 上月末：普票 100、专票 400 待付；科技专票预结 350
        var previous = trends.get(trends.size() - 2);
        assertThat(previous.month()).isEqualTo(lastMonth);
        assertThat(previous.payableBalance()).isEqualByComparingTo("500.00");
        assertThat(previous.preSettledBalance()).isEqualByComparingTo("350.00");
        assertThat(current.settledByChannel()).containsKeys("default_normal", "default_special", "tech_normal", "tech_special");
    }

    @Test
    void rejectsAFileWhoseContentDoesNotMatchItsDeclaredType() {
        when(invoiceMapper.selectById(3L)).thenReturn(invoice(3L, 8L, "PENDING"));
        // 声称是 PNG但内容不匹配
        MockMultipartFile file = new MockMultipartFile(
                "file", "fake.png", "image/png", "not a png".getBytes());

        assertThatThrownBy(() -> service.uploadInvoiceFile(3L, file))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(40003);
        verify(invoiceMapper, never()).update(
                isNull(), org.mockito.ArgumentMatchers.<Wrapper<Invoice>>any());
    }

    @Test
    void rejectsACorruptedImageWithAValidSignature() {
        when(invoiceMapper.selectById(6L)).thenReturn(invoice(6L, 8L, "PENDING"));
        byte[] corruptedPng = new byte[]{
                (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x00
        };
        MockMultipartFile file = new MockMultipartFile(
                "file", "broken.png", "image/png", corruptedPng);

        assertThatThrownBy(() -> service.uploadInvoiceFile(6L, file))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(40003);
        verify(invoiceMapper, never()).update(
                isNull(), org.mockito.ArgumentMatchers.<Wrapper<Invoice>>any());
    }

    @Test
    void rejectsAnImageThatExceedsConfiguredDimensions() throws Exception {
        when(invoiceMapper.selectById(7L)).thenReturn(invoice(7L, 8L, "PENDING"));
        ReflectionTestUtils.setField(java.util.Objects.requireNonNull(service), "maxImageWidth", 1);
        MockMultipartFile file = new MockMultipartFile(
                "file", "large.png", "image/png", imageBytes("png", 2, 2));

        assertThatThrownBy(() -> service.uploadInvoiceFile(7L, file))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(41301);
    }

    @Test
    void preventsAnotherUserFromDownloadingTheInvoice() throws Exception {
        Invoice completed = invoice(4L, 8L, "COMPLETED");
        completed.setFilePath("stored.png");
        completed.setFileName("发票.png");
        Files.write(uploadDirectory.resolve("stored.png"), imageBytes("png", 2, 2));
        when(invoiceMapper.selectById(4L)).thenReturn(completed);

        assertThatThrownBy(() -> service.downloadInvoiceFile(4L, 9L, false))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(40301);

        InvoiceService.InvoiceDownload adminDownload = service.downloadInvoiceFile(4L, 9L, true);
        assertThat(adminDownload.fileName()).isEqualTo("发票.png");
        assertThat(adminDownload.contentType()).isEqualTo("image/png");
    }

    @Test
    void rejectsPdfUploadWithBadRequest() {
        when(invoiceMapper.selectById(5L)).thenReturn(invoice(5L, 8L, "PENDING"));
        MockMultipartFile file = new MockMultipartFile(
                "file", "发票.pdf", "application/pdf", "%PDF-1.7 demo".getBytes());

        assertThatThrownBy(() -> service.uploadInvoiceFile(5L, file))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(40003);
    }

    @Test
    void marksMissingAndUnsupportedFilesAsUnavailable() throws Exception {
        Invoice missing = invoice(8L, 8L, "COMPLETED");
        missing.setFilePath("missing.png");
        missing.setFileName("missing.png");

        Invoice legacyPdf = invoice(9L, 8L, "COMPLETED");
        legacyPdf.setFilePath("legacy.pdf");
        legacyPdf.setFileName("legacy.pdf");
        Files.writeString(uploadDirectory.resolve("legacy.pdf"), "%PDF-1.7");
        when(invoiceMapper.selectList(org.mockito.ArgumentMatchers.<Wrapper<Invoice>>any()))
                .thenReturn(List.of(missing, legacyPdf));

        List<InvoiceResponse> responses = service.getInvoicesByUserId(8L);

        assertThat(responses.get(0).fileExists()).isFalse();
        assertThat(responses.get(0).downloadable()).isFalse();
        assertThat(responses.get(1).fileExists()).isTrue();
        assertThat(responses.get(1).downloadable()).isFalse();
    }

    @Test
    void adminUpdateInvoiceTriggersQuotaAdjustmentWhenAmountChanges() {
        Invoice existing = invoice(14L, 8L, "PENDING");
        existing.setAmount(new BigDecimal("100.00"));
        when(invoiceMapper.selectById(14L)).thenReturn(existing);

        service.adminUpdateInvoice(
                14L, "新示例公司", "ABCDE12345678901",
                new BigDecimal("200.00"), InvoiceService.FIXED_INVOICE_TYPE, "新备注", 1L);

        verify(userQuotaService).adjustQuotaForInvoiceAmountChange(
                8L, new BigDecimal("3.00"), 14L, 1L);
        verify(invoiceMapper).update(isNull(), any());
    }

    @Test
    void updatesProcessedStatusSuccessfullyForOwner() {
        Invoice invoice = invoice(15L, 8L, "COMPLETED");
        invoice.setIsProcessed(false);
        when(invoiceMapper.selectById(15L)).thenReturn(invoice);

        InvoiceResponse response = service.updateInvoiceProcessed(15L, 8L, false, true);

        assertThat(response.id()).isEqualTo(15L);
        verify(invoiceMapper).update(isNull(), any());
    }

    @Test
    void updatesProcessedStatusSuccessfullyForAdmin() {
        Invoice invoice = invoice(16L, 8L, "COMPLETED");
        invoice.setIsProcessed(false);
        when(invoiceMapper.selectById(16L)).thenReturn(invoice);

        InvoiceResponse response = service.updateInvoiceProcessed(16L, 1L, true, true);

        assertThat(response.id()).isEqualTo(16L);
        verify(invoiceMapper).update(isNull(), any());
    }

    @Test
    void throwsForbiddenWhenNonOwnerUpdatesProcessedStatus() {
        Invoice invoice = invoice(17L, 8L, "COMPLETED");
        when(invoiceMapper.selectById(17L)).thenReturn(invoice);

        assertThatThrownBy(() -> service.updateInvoiceProcessed(17L, 99L, false, true))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(40301);
        verify(invoiceMapper, never()).update(isNull(), any());
    }

    @Test
    void throwsUnprocessableWhenInvoiceIsNotCompleted() {
        Invoice invoice = invoice(18L, 8L, "PENDING");
        when(invoiceMapper.selectById(18L)).thenReturn(invoice);

        assertThatThrownBy(() -> service.updateInvoiceProcessed(18L, 8L, false, true))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(42201);
        verify(invoiceMapper, never()).update(isNull(), any());
    }

    @Test
    void batchUpdatesInvoiceProcessedForOwner() {
        when(invoiceMapper.update(isNull(), any())).thenReturn(2);

        int updatedCount = service.batchUpdateInvoiceProcessed(List.of(10L, 11L), 8L, false, true);

        assertThat(updatedCount).isEqualTo(2);
        verify(invoiceMapper).update(isNull(), any());
    }

    @Test
    void batchUpdatesInvoiceProcessedReturnsZeroForEmptyList() {
        int updatedCount = service.batchUpdateInvoiceProcessed(List.of(), 8L, false, true);

        assertThat(updatedCount).isEqualTo(0);
        verify(invoiceMapper, never()).update(isNull(), any());
    }

    @Test
    void allowsCreatingInvoiceWithNullOrCustomTaxNumber() {
        when(invoiceMapper.selectOne(any())).thenReturn(null);
        when(invoiceMapper.insert(any(Invoice.class))).thenAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(100L);
            return 1;
        });

        InvoiceResponse response = service.createInvoice(
                8L,
                "idemp-custom-tax-1",
                "张三（个人）",
                null,
                new BigDecimal("50.00"),
                "技术服务费",
                "个人申请发票"
        );

        assertThat(response.id()).isEqualTo(100L);
        assertThat(response.taxNumber()).isNull();
        assertThat(response.companyName()).isEqualTo("张三（个人）");
    }

    @Test
    void rejectsInvoiceWithTaxNumberExceeding100Chars() {
        assertThatThrownBy(() -> service.createInvoice(
                8L,
                "idemp-tax-too-long",
                "某公司",
                "A".repeat(101),
                new BigDecimal("50.00"),
                "技术服务费",
                null
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessage("税号不能超过 100 个字符");
    }

    @Test
    void cancelInvoice_byOwner_success() {
        Long invoiceId = 100L;
        Long userId = 8L;
        Invoice pendingInvoice = invoice(invoiceId, userId, "PENDING");
        pendingInvoice.setAmount(new BigDecimal("420.00"));
        when(invoiceMapper.selectById(invoiceId)).thenReturn(pendingInvoice);
        when(invoiceMapper.update(isNull(), org.mockito.ArgumentMatchers.<Wrapper<Invoice>>any())).thenAnswer(invocation -> {
            pendingInvoice.setStatus("CANCELLED");
            return 1;
        });

        InvoiceResponse response = service.cancelInvoice(invoiceId, userId, false);

        assertThat(response).isNotNull();
        assertThat(response.status()).isEqualTo("CANCELLED");
        verify(userQuotaService).refundQuota(userId, new BigDecimal("12.60"), invoiceId, "取消发票申请");
    }

    @Test
    void cancelInvoice_byAdmin_success() {
        Long invoiceId = 101L;
        Long ownerId = 8L;
        Long adminId = 1L;
        Invoice pendingInvoice = invoice(invoiceId, ownerId, "PENDING");
        pendingInvoice.setAmount(new BigDecimal("500.00"));
        when(invoiceMapper.selectById(invoiceId)).thenReturn(pendingInvoice);
        when(invoiceMapper.update(isNull(), org.mockito.ArgumentMatchers.<Wrapper<Invoice>>any())).thenAnswer(invocation -> {
            pendingInvoice.setStatus("CANCELLED");
            return 1;
        });

        InvoiceResponse response = service.cancelInvoice(invoiceId, adminId, true);

        assertThat(response).isNotNull();
        assertThat(response.status()).isEqualTo("CANCELLED");
        verify(userQuotaService).refundQuota(ownerId, new BigDecimal("15.00"), invoiceId, "取消发票申请");
    }

    @Test
    void cancelInvoice_byOtherUser_forbidden() {
        Long invoiceId = 102L;
        Long ownerId = 8L;
        Long otherUserId = 9L;
        Invoice pendingInvoice = invoice(invoiceId, ownerId, "PENDING");
        when(invoiceMapper.selectById(invoiceId)).thenReturn(pendingInvoice);

        assertThatThrownBy(() -> service.cancelInvoice(invoiceId, otherUserId, false))
                .isInstanceOf(BusinessException.class)
                .hasMessage("无权取消其他用户的发票");
        verify(userQuotaService, never()).refundQuota(any(), any(), any(), any());
    }

    @Test
    void cancelInvoice_completedInvoice_throwsException() {
        Long invoiceId = 103L;
        Long userId = 8L;
        Invoice completedInvoice = invoice(invoiceId, userId, "COMPLETED");
        when(invoiceMapper.selectById(invoiceId)).thenReturn(completedInvoice);

        assertThatThrownBy(() -> service.cancelInvoice(invoiceId, userId, false))
                .isInstanceOf(BusinessException.class)
                .hasMessage("只能取消待开票的发票申请");
        verify(userQuotaService, never()).refundQuota(any(), any(), any(), any());
    }

    @Test
    void cancelInvoice_alreadyCancelled_throwsException() {
        Long invoiceId = 104L;
        Long userId = 8L;
        Invoice cancelledInvoice = invoice(invoiceId, userId, "CANCELLED");
        when(invoiceMapper.selectById(invoiceId)).thenReturn(cancelledInvoice);

        assertThatThrownBy(() -> service.cancelInvoice(invoiceId, userId, false))
                .isInstanceOf(BusinessException.class)
                .hasMessage("只能取消待开票的发票申请");
        verify(userQuotaService, never()).refundQuota(any(), any(), any(), any());
    }

    @Test
    void cancelInvoice_optimisticLockConflict_throwsException() {
        Long invoiceId = 105L;
        Long userId = 8L;
        Invoice pendingInvoice = invoice(invoiceId, userId, "PENDING");
        pendingInvoice.setAmount(new BigDecimal("100.00"));
        when(invoiceMapper.selectById(invoiceId)).thenReturn(pendingInvoice);
        when(invoiceMapper.update(isNull(), org.mockito.ArgumentMatchers.<Wrapper<Invoice>>any())).thenReturn(0);

        assertThatThrownBy(() -> service.cancelInvoice(invoiceId, userId, false))
                .isInstanceOf(BusinessException.class)
                .hasMessage("该发票已被处理，无法取消");
        verify(userQuotaService, never()).refundQuota(any(), any(), any(), any());
    }

    @Test
    void applyRedFlush_success() {
        Long invoiceId = 201L;
        Long userId = 8L;
        Invoice completedInvoice = invoice(invoiceId, userId, "COMPLETED");
        completedInvoice.setRedFlushStatus("NONE");
        when(invoiceMapper.selectById(invoiceId)).thenReturn(completedInvoice);
        when(invoiceMapper.update(isNull(), org.mockito.ArgumentMatchers.<Wrapper<Invoice>>any())).thenReturn(1);

        InvoiceResponse response = service.applyRedFlush(invoiceId, userId, "税号填错了");
        assertThat(response).isNotNull();
        verify(invoiceMapper).update(isNull(), org.mockito.ArgumentMatchers.<Wrapper<Invoice>>any());
    }

    @Test
    void applyRedFlush_forbiddenForDifferentUser() {
        Long invoiceId = 202L;
        Invoice completedInvoice = invoice(invoiceId, 8L, "COMPLETED");
        when(invoiceMapper.selectById(invoiceId)).thenReturn(completedInvoice);

        assertThatThrownBy(() -> service.applyRedFlush(invoiceId, 999L, "税号填错了"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("无权申请其他用户的发票红冲");
    }

    @Test
    void applyRedFlush_rejectsWhenNotCompleted() {
        Long invoiceId = 203L;
        Long userId = 8L;
        Invoice pendingInvoice = invoice(invoiceId, userId, "PENDING");
        when(invoiceMapper.selectById(invoiceId)).thenReturn(pendingInvoice);

        assertThatThrownBy(() -> service.applyRedFlush(invoiceId, userId, "申请红冲"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("只有已开票的发票可以申请红冲");
    }

    @Test
    void applyRedFlush_rejectsDuplicatePending() {
        Long invoiceId = 204L;
        Long userId = 8L;
        Invoice pendingInvoice = invoice(invoiceId, userId, "COMPLETED");
        pendingInvoice.setRedFlushStatus("PENDING");
        when(invoiceMapper.selectById(invoiceId)).thenReturn(pendingInvoice);

        assertThatThrownBy(() -> service.applyRedFlush(invoiceId, userId, "重复申请"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("该发票已有待处理的红冲申请，请勿重复提交");
    }

    @Test
    void confirmRedFlush_successAndRefundsQuota() {
        Long invoiceId = 205L;
        Long operatorId = 1L;
        Invoice completedInvoice = invoice(invoiceId, 8L, "COMPLETED");
        completedInvoice.setRedFlushStatus("PENDING");
        completedInvoice.setAmount(new BigDecimal("150.00"));
        when(invoiceMapper.selectById(invoiceId)).thenReturn(completedInvoice);
        when(invoiceMapper.update(isNull(), org.mockito.ArgumentMatchers.<Wrapper<Invoice>>any())).thenReturn(1);

        InvoiceResponse response = service.confirmRedFlush(invoiceId, operatorId, "已作废处理");
        assertThat(response).isNotNull();
        verify(userQuotaService).refundQuota(eq(8L), eq(new BigDecimal("4.50")), eq(invoiceId), org.mockito.ArgumentMatchers.contains("发票红冲退还额度"), eq(operatorId), eq("ADMIN"));
    }

    @Test
    void directRedFlush_successWithoutUserApply() {
        Long invoiceId = 208L;
        Long operatorId = 1L;
        Invoice completedInvoice = invoice(invoiceId, 8L, "COMPLETED");
        completedInvoice.setRedFlushStatus("NONE");
        completedInvoice.setAmount(new BigDecimal("200.00"));
        when(invoiceMapper.selectById(invoiceId)).thenReturn(completedInvoice);
        when(invoiceMapper.update(isNull(), org.mockito.ArgumentMatchers.<Wrapper<Invoice>>any())).thenReturn(1);

        InvoiceResponse response = service.confirmRedFlush(invoiceId, operatorId, "开票员直接作废重开");
        assertThat(response).isNotNull();
        verify(userQuotaService).refundQuota(eq(8L), eq(new BigDecimal("6.00")), eq(invoiceId), org.mockito.ArgumentMatchers.contains("发票红冲退还额度"), eq(operatorId), eq("ADMIN"));
    }

    @Test
    void adminUpdateInvoice_rejectsPendingOrCompletedRedFlush() {
        Invoice pendingFlush = invoice(301L, 8L, "COMPLETED");
        pendingFlush.setRedFlushStatus("PENDING");
        when(invoiceMapper.selectById(301L)).thenReturn(pendingFlush);

        assertThatThrownBy(() -> service.adminUpdateInvoice(
                301L, "新示例公司", "ABCDE12345678901",
                new BigDecimal("100.00"), InvoiceService.FIXED_INVOICE_TYPE, "新备注", 1L))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(42201);

        Invoice completedFlush = invoice(302L, 8L, "COMPLETED");
        completedFlush.setRedFlushStatus("COMPLETED");
        when(invoiceMapper.selectById(302L)).thenReturn(completedFlush);

        assertThatThrownBy(() -> service.adminUpdateInvoice(
                302L, "新示例公司", "ABCDE12345678901",
                new BigDecimal("100.00"), InvoiceService.FIXED_INVOICE_TYPE, "新备注", 1L))
                .isInstanceOf(BusinessException.class)
                .extracting("code")
                .isEqualTo(42201);
    }

    @Test
    void rejectRedFlush_successAndRecordsReason() {
        Long invoiceId = 206L;
        Long operatorId = 1L;
        Invoice completedInvoice = invoice(invoiceId, 8L, "COMPLETED");
        completedInvoice.setRedFlushStatus("PENDING");
        when(invoiceMapper.selectById(invoiceId)).thenReturn(completedInvoice);
        when(invoiceMapper.update(isNull(), org.mockito.ArgumentMatchers.<Wrapper<Invoice>>any())).thenReturn(1);

        InvoiceResponse response = service.rejectRedFlush(invoiceId, operatorId, "发票已入账不可红冲");
        assertThat(response).isNotNull();
        verify(userQuotaService, never()).refundQuota(any(), any(), any(), any());
        verify(userQuotaService, never()).refundQuota(any(), any(), any(), any(), any(), any());
    }

    @Test
    void getPendingRedFlushCount_returnsCorrectCount() {
        when(invoiceMapper.selectCount(org.mockito.ArgumentMatchers.<Wrapper<Invoice>>any())).thenReturn(3L);
        long count = service.getPendingRedFlushCount();
        assertThat(count).isEqualTo(3L);
    }

    private byte[] imageBytes(String format, int width, int height) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            assertThat(ImageIO.write(image, format, output)).isTrue();
            return output.toByteArray();
        }
    }

    private Invoice invoice(Long id, Long userId, String status) {
        Invoice invoice = new Invoice();
        invoice.setId(id);
        invoice.setUserId(userId);
        invoice.setStatus(status);
        invoice.setCompanyName("示例公司");
        invoice.setTaxNumber("ABCDEFGHIJKLMNO");
        invoice.setAmount(new BigDecimal("100.00"));
        invoice.setInvoiceType(InvoiceService.FIXED_INVOICE_TYPE);
        return invoice;
    }

    private BatchInvoiceItemRequest batchItem(int rowNumber, String companyName,
                                              String taxNumber, String amount) {
        BatchInvoiceItemRequest item = new BatchInvoiceItemRequest();
        item.setRowNumber(rowNumber);
        item.setCompanyName(companyName);
        item.setTaxNumber(taxNumber);
        item.setAmount(amount);
        item.setInvoiceType(InvoiceService.FIXED_INVOICE_TYPE);
        return item;
    }

    private Invoice batchInvoice(Long id, Long batchId, int rowNumber, String companyName,
                                 String taxNumber, String amount) {
        Invoice invoice = invoice(id, 8L, "PENDING");
        invoice.setBatchId(batchId);
        invoice.setBatchRowNumber(rowNumber);
        invoice.setCompanyName(companyName);
        invoice.setTaxNumber(taxNumber);
        invoice.setAmount(new BigDecimal(amount));
        return invoice;
    }

    @Test
    void normalInvoiceDeducts1xQuota() {
        when(invoiceMapper.selectOne(any())).thenReturn(null);
        doAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(501L);
            return 1;
        }).when(invoiceMapper).insert(any(Invoice.class));

        InvoiceResponse response = service.createInvoice(
                8L, "key-normal-1x", "测试公司", "91110000MA00000001",
                new BigDecimal("100.00"), "技术服务费", "NORMAL", "普票备注"
        );

        assertThat(response.invoiceCategory()).isEqualTo("NORMAL");
        verify(userQuotaService).deductQuota(eq(8L), eq(new BigDecimal("3.00")), eq(501L),
                org.mockito.ArgumentMatchers.contains("普通公司普票，免税 + 3% = 扣除费率 3%"));
    }

    @Test
    void createInvoiceDefaultsTaxRateToExempt() {
        when(invoiceMapper.selectOne(any())).thenReturn(null);
        doAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(901L);
            return 1;
        }).when(invoiceMapper).insert(any(Invoice.class));

        InvoiceResponse response = service.createInvoice(
                8L, "key-tax-rate-default", "测试公司", "91110000MA00000001",
                new BigDecimal("100.00"), "技术服务费", "NORMAL", "普票备注"
        );

        assertThat(response.taxRate()).isEqualTo("EXEMPT");
        // 免税按 0% 计：扣除费率 = 0% + 3% = 3%
        verify(userQuotaService).deductQuota(eq(8L), eq(new BigDecimal("3.00")), eq(901L),
                org.mockito.ArgumentMatchers.contains("普通公司普票，免税 + 3% = 扣除费率 3%"));
    }

    @Test
    void createInvoiceAcceptsTaxRateAndAliases() {
        when(invoiceMapper.selectOne(any())).thenReturn(null);
        doAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(902L);
            return 1;
        }).when(invoiceMapper).insert(any(Invoice.class));

        InvoiceResponse response = service.createInvoice(
                8L, "key-tax-rate-6", "测试公司", "91110000MA00000001",
                new BigDecimal("100.00"), "技术服务费", "NORMAL", "TECH", null,
                null, null, "0.05"
        );

        assertThat(response.taxRate()).isEqualTo("5%");
        assertThat(service.normalizeTaxRate("免税")).isEqualTo("EXEMPT");
        assertThat(service.normalizeTaxRate("1")).isEqualTo("1%");
        assertThat(service.normalizeTaxRate(" 3％ ")).isEqualTo("3%");
        assertThat(service.normalizeTaxRate("0.07")).isEqualTo("7%");
        assertThat(service.normalizeTaxRate("0.1")).isEqualTo("10%");
        assertThat(service.normalizeTaxRate("13")).isEqualTo("13%");
        assertThat(service.normalizeTaxRate("14%")).isEqualTo("14%");
        assertThat(service.validateTaxRate("14%")).isNotNull();
        assertThat(service.validateTaxRate(service.normalizeTaxRate("6.5%"))).isNotNull();
    }

    @Test
    void allowedTaxRatesFollowSellerCompanyAndInvoiceCategory() {
        assertThat(InvoiceService.allowedTaxRates("DEFAULT", "NORMAL"))
                .containsExactly("EXEMPT", "6%", "7%", "8%", "9%", "10%", "11%", "12%", "13%");
        assertThat(InvoiceService.allowedTaxRates("DEFAULT", "VAT_SPECIAL"))
                .containsExactly("6%", "7%", "8%", "9%", "10%", "11%", "12%", "13%");
        assertThat(InvoiceService.allowedTaxRates("TECH", "NORMAL"))
                .containsExactly("EXEMPT", "1%", "2%", "3%", "4%", "5%");
        assertThat(InvoiceService.allowedTaxRates("TECH", "VAT_SPECIAL"))
                .containsExactly("1%", "3%");
    }

    @Test
    void validateTaxRateReturnsCombinationSpecificMessages() {
        assertThat(service.validateTaxRate("5%", "DEFAULT", "NORMAL")).isEqualTo("普通公司普票仅支持免税、6%~13%");
        assertThat(service.validateTaxRate("5%", "DEFAULT", "VAT_SPECIAL")).isEqualTo("普通公司专票仅支持 6%~13%");
        assertThat(service.validateTaxRate("6%", "TECH", "NORMAL")).isEqualTo("科技公司普票仅支持免税、1%~5%");
        assertThat(service.validateTaxRate("EXEMPT", "TECH", "VAT_SPECIAL")).isEqualTo("专票必须选择税率，不支持免税");
        assertThat(service.validateTaxRate("13%", "TECH", "VAT_SPECIAL")).isEqualTo("科技公司专票仅支持 1%、3%");
        assertThat(service.validateTaxRate("2%", "TECH", "VAT_SPECIAL")).isEqualTo("科技公司专票仅支持 1%、3%");
        assertThat(service.validateTaxRate("3%", "TECH", "VAT_SPECIAL")).isNull();
        assertThat(service.validateTaxRate("EXEMPT", "DEFAULT", "NORMAL")).isNull();
    }

    @Test
    void createInvoiceRejectsUnsupportedTaxRate() {
        assertThatThrownBy(() -> service.createInvoice(
                8L, "key-tax-rate-bad", "测试公司", "91110000MA00000001",
                new BigDecimal("100.00"), "技术服务费", "NORMAL", "DEFAULT", null,
                null, null, "14%"
        )).isInstanceOfSatisfying(BusinessException.class, ex -> {
            assertThat(ex.getCode()).isEqualTo(40003);
            assertThat(ex.getMessage()).contains("税率");
        });
        verify(invoiceMapper, never()).insert(any(Invoice.class));
    }

    @Test
    void defaultSellerCompanyRejectsRatesBelowSixPercent() {
        for (String category : List.of("NORMAL", "VAT_SPECIAL")) {
            for (String taxRate : List.of("1%", "3%", "5%")) {
                assertThatThrownBy(() -> service.createInvoice(
                        8L, "key-default-tax-" + category + taxRate, "测试公司", "91110000MA00000001",
                        new BigDecimal("100.00"), "技术服务费", category, "DEFAULT", null,
                        null, null, taxRate
                )).isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(40003);
                    assertThat(ex.getMessage()).isEqualTo("NORMAL".equals(category)
                            ? "普通公司普票仅支持免税、6%~13%" : "普通公司专票仅支持 6%~13%");
                });
            }
        }
        verify(invoiceMapper, never()).insert(any(Invoice.class));
    }

    @Test
    void defaultSellerCompanyAcceptsSixToThirteenPercent() {
        when(invoiceMapper.selectOne(any())).thenReturn(null);
        doAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(905L);
            return 1;
        }).when(invoiceMapper).insert(any(Invoice.class));

        InvoiceResponse response = service.createInvoice(
                8L, "key-default-normal-9", "测试公司", "91110000MA00000001",
                new BigDecimal("100.00"), "技术服务费", "NORMAL", "DEFAULT", null,
                null, null, "9%"
        );

        assertThat(response.taxRate()).isEqualTo("9%");
        // 扣除费率 = 税率 9% + 加点 3% = 12%
        assertThat(response.feeRate()).isEqualByComparingTo(new BigDecimal("0.1200"));
        assertThat(response.deductedQuota()).isEqualByComparingTo(new BigDecimal("12.00"));
        verify(userQuotaService).deductQuota(8L, new BigDecimal("12.00"), 905L,
                "开票扣除 (普通公司普票，税率 9% + 3% = 扣除费率 12%)");
    }

    @Test
    void specialInvoiceRequiresTaxRateAndRejectsExempt() {
        for (String seller : List.of("DEFAULT", "TECH")) {
            for (String taxRate : java.util.Arrays.asList(null, "", "免税", "EXEMPT")) {
                assertThatThrownBy(() -> service.createInvoice(
                        8L, "key-special-exempt-" + seller + taxRate, "测试公司", "91110000MA00000001",
                        new BigDecimal("100.00"), "技术服务费", "VAT_SPECIAL", seller, null,
                        null, null, taxRate
                )).isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(40003);
                    assertThat(ex.getMessage()).isEqualTo("专票必须选择税率，不支持免税");
                });
            }
        }
        verify(invoiceMapper, never()).insert(any(Invoice.class));
    }

    @Test
    void techSellerCompanySpecialInvoiceAcceptsThreePercent() {
        when(invoiceMapper.selectOne(any())).thenReturn(null);
        doAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(904L);
            return 1;
        }).when(invoiceMapper).insert(any(Invoice.class));

        InvoiceResponse response = service.createInvoice(
                8L, "key-tech-special-3", "测试公司", "91110000MA00000001",
                new BigDecimal("100.00"), "技术服务费", "VAT_SPECIAL", "TECH", null,
                null, null, "3%"
        );

        assertThat(response.taxRate()).isEqualTo("3%");
    }

    @Test
    void techSellerCompanySpecialInvoiceRejectsRatesOtherThanOneAndThreePercent() {
        assertThatThrownBy(() -> service.createInvoice(
                8L, "key-tech-special-13", "测试公司", "91110000MA00000001",
                new BigDecimal("100.00"), "技术服务费", "VAT_SPECIAL", "TECH", null,
                null, null, "13%"
        )).isInstanceOfSatisfying(BusinessException.class, ex -> {
            assertThat(ex.getCode()).isEqualTo(40003);
            assertThat(ex.getMessage()).isEqualTo("科技公司专票仅支持 1%、3%");
        });
        verify(invoiceMapper, never()).insert(any(Invoice.class));
    }

    @Test
    void openApiRejectsUnsupportedTaxRateForDefaultSellerCompany() {
        assertThatThrownBy(() -> service.createOpenInvoice(
                8L, "out-default-6", null, "测试公司", "91110000MA00000001",
                new BigDecimal("100.00"), "技术服务费", "VAT_SPECIAL", "DEFAULT", null,
                null, null, "5%"
        )).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getCode()).isEqualTo(40003));
        verify(invoiceMapper, never()).insert(any(Invoice.class));
    }

    @Test
    void openApiRejectsSpecialInvoiceWithoutTaxRate() {
        assertThatThrownBy(() -> service.createOpenInvoice(
                8L, "out-special-no-rate", null, "测试公司", "91110000MA00000001",
                new BigDecimal("100.00"), "技术服务费", "VAT_SPECIAL", "TECH", null,
                null, null, null
        )).isInstanceOfSatisfying(BusinessException.class, ex -> {
            assertThat(ex.getCode()).isEqualTo(40003);
            assertThat(ex.getMessage()).isEqualTo("专票必须选择税率，不支持免税");
        });
        verify(invoiceMapper, never()).insert(any(Invoice.class));
    }

    @Test
    void repeatedRequestWithDifferentTaxRateConflicts() {
        Invoice existing = invoice(903L, 8L, "PENDING");
        existing.setCompanyName("测试公司");
        existing.setTaxNumber("91110000MA00000001");
        existing.setAmount(new BigDecimal("100.00"));
        existing.setInvoiceType("技术服务费");
        existing.setInvoiceCategory("NORMAL");
        existing.setSellerCompany("TECH");
        existing.setTaxRate("EXEMPT");
        when(invoiceMapper.selectOne(any())).thenReturn(existing);

        assertThatThrownBy(() -> service.createInvoice(
                8L, "key-tax-rate-repeat", "测试公司", "91110000MA00000001",
                new BigDecimal("100.00"), "技术服务费", "NORMAL", "TECH", null,
                null, null, "1%"
        )).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getCode()).isEqualTo(40902));
    }

    @Test
    void specialVatInvoiceDeductsTaxRatePlusFourPercent() {
        when(invoiceMapper.selectOne(any())).thenReturn(null);
        doAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(502L);
            return 1;
        }).when(invoiceMapper).insert(any(Invoice.class));

        InvoiceResponse response = service.createInvoice(
                8L, "key-special-3x", "测试公司", "91110000MA00000002",
                new BigDecimal("100.00"), "技术服务费", "VAT_SPECIAL", "DEFAULT", "专票备注",
                null, null, "6%"
        );

        assertThat(response.invoiceCategory()).isEqualTo("VAT_SPECIAL");
        // 专票扣除 3 倍额度：100.00 * 3 = 300.00
        verify(userQuotaService).deductQuota(8L, new BigDecimal("10.00"), 502L, "开票扣除 (普通公司专票，税率 6% + 4% = 扣除费率 10%)");
    }

    @Test
    void cancellingSpecialVatInvoiceRefundsRecordedDeductAmount() {
        Invoice invoice = invoice(503L, 8L, "PENDING");
        invoice.setAmount(new BigDecimal("100.00"));
        invoice.setInvoiceCategory("VAT_SPECIAL");
        invoice.setTaxRate("6%");
        invoice.setFeeRate(new BigDecimal("0.1000"));
        invoice.setDeductedQuota(new BigDecimal("9.00")); // 开票时实际扣除金额，退还时原样退回（不按当前费率重算）
        when(invoiceMapper.selectById(503L)).thenReturn(invoice);
        when(invoiceMapper.update(any(), any())).thenReturn(1);

        service.cancelInvoice(503L, 8L);

        // 取消专票退还 3 倍额度：300.00
        verify(userQuotaService).refundQuota(8L, new BigDecimal("9.00"), 503L, "取消发票申请");
    }

    @Test
    void confirmingRedFlushOnSpecialVatInvoiceRefundsRecordedDeductAmount() {
        Invoice invoice = invoice(504L, 8L, "COMPLETED");
        invoice.setAmount(new BigDecimal("100.00"));
        invoice.setInvoiceCategory("VAT_SPECIAL");
        invoice.setTaxRate("6%");
        invoice.setFeeRate(new BigDecimal("0.1000"));
        invoice.setDeductedQuota(new BigDecimal("9.00")); // 开票时实际扣除金额，退还时原样退回（不按当前费率重算）
        invoice.setRedFlushStatus("PENDING");
        when(invoiceMapper.selectById(504L)).thenReturn(invoice);
        when(invoiceMapper.update(any(), any())).thenReturn(1);

        service.confirmRedFlush(504L, 1L, "冲红完成");

        // 红冲专票退还 3 倍额度：300.00
        verify(userQuotaService).refundQuota(eq(8L), eq(new BigDecimal("9.00")), eq(504L), any(), eq(1L), eq("ADMIN"));
    }

    @Test
    void techCompanyNormalInvoiceDeductsTaxRatePlusFourPercent() {
        when(invoiceMapper.selectOne(any())).thenReturn(null);
        doAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(601L);
            return 1;
        }).when(invoiceMapper).insert(any(Invoice.class));

        InvoiceResponse response = service.createInvoice(
                8L, "key-tech-normal", "测试公司", "91110000MA00000003",
                new BigDecimal("100.00"), "技术服务费", "NORMAL", "TECH", "科技公司普票备注"
        );

        assertThat(response.invoiceCategory()).isEqualTo("NORMAL");
        assertThat(response.sellerCompany()).isEqualTo("TECH");
        assertThat(response.feeRate()).isEqualByComparingTo(new BigDecimal("0.0400"));
        // 科技公司普票免税：100.00 × (0% + 4%) = 4.00
        assertThat(response.deductedQuota()).isEqualByComparingTo(new BigDecimal("4.00"));
        verify(userQuotaService).deductQuota(8L, new BigDecimal("4.00"), 601L, "开票扣除 (科技公司普票，免税 + 4% = 扣除费率 4%)");
    }

    @Test
    void techCompanySpecialVatInvoiceDeductsTaxRatePlusFivePercent() {
        when(invoiceMapper.selectOne(any())).thenReturn(null);
        doAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(602L);
            return 1;
        }).when(invoiceMapper).insert(any(Invoice.class));

        InvoiceResponse response = service.createInvoice(
                8L, "key-tech-special", "测试公司", "91110000MA00000004",
                new BigDecimal("100.00"), "技术服务费", "VAT_SPECIAL", "TECH", "科技公司专票备注",
                null, null, "1%"
        );

        assertThat(response.invoiceCategory()).isEqualTo("VAT_SPECIAL");
        assertThat(response.sellerCompany()).isEqualTo("TECH");
        assertThat(response.feeRate()).isEqualByComparingTo(new BigDecimal("0.0600"));
        // 科技公司专票 1%：100.00 × (1% + 5%) = 6.00
        assertThat(response.deductedQuota()).isEqualByComparingTo(new BigDecimal("6.00"));
        verify(userQuotaService).deductQuota(8L, new BigDecimal("6.00"), 602L, "开票扣除 (科技公司专票，税率 1% + 5% = 扣除费率 6%)");
    }

    @Test
    void cancellingTechCompanyInvoiceRefundsExactDeductedQuota() {
        Invoice invoice = invoice(603L, 8L, "PENDING");
        invoice.setAmount(new BigDecimal("100.00"));
        invoice.setInvoiceCategory("VAT_SPECIAL");
        invoice.setSellerCompany("TECH");
        invoice.setDeductedQuota(new BigDecimal("10.00"));
        when(invoiceMapper.selectById(603L)).thenReturn(invoice);
        when(invoiceMapper.update(any(), any())).thenReturn(1);

        service.cancelInvoice(603L, 8L);

        // 取消科技专票按开票时实际扣除金额原样退还
        verify(userQuotaService).refundQuota(8L, new BigDecimal("10.00"), 603L, "取消发票申请");
    }

    @Test
    void confirmingRedFlushOnTechCompanyInvoiceRefundsExactDeductedQuota() {
        Invoice invoice = invoice(604L, 8L, "COMPLETED");
        invoice.setAmount(new BigDecimal("100.00"));
        invoice.setInvoiceCategory("NORMAL");
        invoice.setSellerCompany("TECH");
        invoice.setDeductedQuota(new BigDecimal("4.00"));
        invoice.setRedFlushStatus("PENDING");
        when(invoiceMapper.selectById(604L)).thenReturn(invoice);
        when(invoiceMapper.update(any(), any())).thenReturn(1);

        service.confirmRedFlush(604L, 1L, "冲红完成");

        // 红冲科技普票按开票时实际扣除金额原样退还
        verify(userQuotaService).refundQuota(eq(8L), eq(new BigDecimal("4.00")), eq(604L), any(), eq(1L), eq("ADMIN"));
    }

    @Test
    void adminUpdatingCategoryFromNormalToSpecialAdjustsQuotaDiff() {
        Invoice invoice = invoice(505L, 8L, "PENDING");
        invoice.setAmount(new BigDecimal("100.00"));
        invoice.setInvoiceCategory("NORMAL");
        when(invoiceMapper.selectById(505L)).thenReturn(invoice);
        when(invoiceMapper.update(any(), any())).thenReturn(1);

        service.adminUpdateInvoice(505L, "新公司", "91110000MA00000003",
                new BigDecimal("100.00"), "技术服务费", "VAT_SPECIAL", "DEFAULT", "改专票", 1L,
                null, null, "6%");

        // 额度从 100 变 300，差额为 +200.00
        verify(userQuotaService).adjustQuotaForInvoiceAmountChange(8L, new BigDecimal("7.00"), 505L, 1L);
    }

    @Test
    void acceptsChineseCategoryAliasesAndNormalizes() {
        when(invoiceMapper.selectOne(any())).thenReturn(null);
        doAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(506L);
            return 1;
        }).when(invoiceMapper).insert(any(Invoice.class));

        InvoiceResponse response = service.createInvoice(
                8L, "key-chinese-alias", "测试公司", "91110000MA00000004",
                new BigDecimal("100.00"), "技术服务费", "专票", "DEFAULT", "别名测试",
                null, null, "13%"
        );

        assertThat(response.invoiceCategory()).isEqualTo("VAT_SPECIAL");
        verify(userQuotaService).deductQuota(8L, new BigDecimal("17.00"), 506L, "开票扣除 (普通公司专票，税率 13% + 4% = 扣除费率 17%)");
    }

    @Test
    void rejectsRepeatedRequestWhenInvoiceCategoryDiffers() {
        Invoice existing = invoice(507L, 8L, "PENDING");
        existing.setCompanyName("测试公司");
        existing.setTaxNumber("91110000MA00000005");
        existing.setAmount(new BigDecimal("100.00"));
        existing.setInvoiceType("技术服务费");
        existing.setInvoiceCategory("NORMAL");
        existing.setIdempotencyKey("key-repeat-cat-mismatch");

        when(invoiceMapper.selectOne(any())).thenReturn(existing);

        assertThatThrownBy(() -> service.createInvoice(
                8L, "key-repeat-cat-mismatch", "测试公司", "91110000MA00000005",
                new BigDecimal("100.00"), "技术服务费", "VAT_SPECIAL", "DEFAULT", null,
                null, null, "6%"
        )).isInstanceOfSatisfying(BusinessException.class, ex -> {
            assertThat(ex.getCode()).isEqualTo(40902);
            assertThat(ex.getMessage()).contains("Idempotency-Key 已用于其他发票申请");
        });
    }

    @Test
    void adminCreateInvoice_deductsQuotaFromDefaultUser() {
        User defaultUser = new User();
        defaultUser.setId(99L);
        defaultUser.setUsername("user");
        defaultUser.setRole("USER");
        defaultUser.setDeleted(0);
        when(userMapper.selectOne(any())).thenReturn(defaultUser);

        when(invoiceMapper.selectOne(any())).thenReturn(null);
        doAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(601L);
            return 1;
        }).when(invoiceMapper).insert(any(Invoice.class));

        InvoiceResponse response = service.createInvoice(
                1L, "ADMIN", "key-admin-create-01", "管理开票公司", "91110000MA00000009",
                new BigDecimal("100.00"), "技术服务费", "NORMAL", "管理员提交测试"
        );

        assertThat(response.userId()).isEqualTo(99L);
        verify(userQuotaService).deductQuota(
                org.mockito.ArgumentMatchers.eq(99L),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("3.00")),
                org.mockito.ArgumentMatchers.eq(601L),
                org.mockito.ArgumentMatchers.contains("管理员代提交, 普通公司普票，免税 + 3% = 扣除费率 3%"),
                org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.eq("ADMIN")
        );
    }

    @Test
    void uploadInvoiceFile_allowsReplacingCompletedInvoiceAndDeletesOldFile() throws Exception {
        Invoice completedInvoice = invoice(701L, 8L, "COMPLETED");
        completedInvoice.setFilePath("old-file-to-delete.png");
        completedInvoice.setFileName("old-file.png");
        Files.write(uploadDirectory.resolve("old-file-to-delete.png"), imageBytes("png", 2, 2));

        when(invoiceMapper.selectById(701L)).thenReturn(completedInvoice);
        when(invoiceMapper.update(isNull(), any())).thenReturn(1);

        MockMultipartFile newFile = new MockMultipartFile(
                "file", "new-file.png", "image/png", imageBytes("png", 2, 2));

        InvoiceResponse response = service.uploadInvoiceFile(701L, newFile);

        assertThat(response.id()).isEqualTo(701L);
        // 旧文件应该被清理
        assertThat(Files.exists(uploadDirectory.resolve("old-file-to-delete.png"))).isFalse();
    }

    @Test
    void batchRejectsTaxRateRowsOutsideSellerAndCategoryRange() {
        BatchInvoiceItemRequest defaultRow = batchItem(2, "普通公司抬头", "ABCDE12345678901", "100.00");
        defaultRow.setTaxRate("3%");
        BatchInvoiceItemRequest techRow = batchItem(3, "科技公司抬头", "ABCDE12345678902", "100.00");
        techRow.setSellerCompany("TECH");
        techRow.setTaxRate("3%");
        BatchInvoiceItemRequest specialRow = batchItem(4, "专票抬头", "ABCDE12345678903", "100.00");
        specialRow.setInvoiceCategory("VAT_SPECIAL");

        assertThatThrownBy(() -> service.createInvoicesBatch(
                8L, "batch-default-tax-rate-1", List.of(defaultRow, techRow, specialRow)))
                .isInstanceOfSatisfying(BatchValidationException.class, exception -> {
                    assertThat(exception.getErrors()).hasSize(2);
                    assertThat(exception.getErrors().get(0)).satisfies(error -> {
                        assertThat(error.rowNumber()).isEqualTo(2);
                        assertThat(error.field()).isEqualTo("taxRate");
                        assertThat(error.message()).isEqualTo("普通公司普票仅支持免税、6%~13%");
                    });
                    assertThat(exception.getErrors().get(1)).satisfies(error -> {
                        assertThat(error.rowNumber()).isEqualTo(4);
                        assertThat(error.field()).isEqualTo("taxRate");
                        assertThat(error.message()).isEqualTo("专票必须选择税率，不支持免税");
                    });
                });
        verify(invoiceMapper, never()).insertBatch(anyList());
    }

    @Test
    void adminUpdateRejectsUnsupportedTaxRateForDefaultSellerCompany() {
        Invoice pending = invoice(705L, 8L, "PENDING");
        pending.setSellerCompany("TECH");
        pending.setTaxRate("5%");
        when(invoiceMapper.selectById(705L)).thenReturn(pending);

        assertThatThrownBy(() -> service.adminUpdateInvoice(
                705L, "示例公司", "ABCDEFGHIJKLMNO", new BigDecimal("100.00"), "技术服务费",
                "NORMAL", "DEFAULT", null, 1L, null, null, "5%"))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(40003));
        verify(invoiceMapper, never()).update(any(), any());
    }

    @Test
    void adminUpdateFallsBackToExemptWhenSwitchingToDefaultSellerWithoutTaxRate() {
        Invoice pending = invoice(706L, 8L, "PENDING");
        pending.setSellerCompany("TECH");
        pending.setTaxRate("5%");
        when(invoiceMapper.selectById(706L)).thenReturn(pending);
        when(invoiceMapper.update(any(), any())).thenReturn(1);

        // 未传税率时原 5% 与普通公司普票不兼容，应自动回落为免税而非报错
        service.adminUpdateInvoice(
                706L, "示例公司", "ABCDEFGHIJKLMNO", new BigDecimal("100.00"), "技术服务费",
                "NORMAL", "DEFAULT", null, 1L, null, null, null);

        verify(invoiceMapper).update(any(), any());
    }

    @Test
    void adminUpdateRequiresTaxRateForLegacyExemptSpecialInvoice() {
        Invoice legacy = invoice(707L, 8L, "PENDING");
        legacy.setInvoiceCategory("VAT_SPECIAL");
        legacy.setTaxRate("EXEMPT");
        when(invoiceMapper.selectById(707L)).thenReturn(legacy);

        // 历史免税专票：未传税率时不自动改值，提示必须选择税率
        assertThatThrownBy(() -> service.adminUpdateInvoice(
                707L, "示例公司", "ABCDEFGHIJKLMNO", new BigDecimal("100.00"), "技术服务费",
                "VAT_SPECIAL", "DEFAULT", null, 1L, null, null, null))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(40003);
                    assertThat(ex.getMessage()).isEqualTo("专票必须选择税率，不支持免税");
                });
        verify(invoiceMapper, never()).update(any(), any());
    }

    @Test
    void adminUpdateInvoice_allowsCompletedInvoiceAmountChange() {
        Invoice completed = invoice(702L, 8L, "COMPLETED");
        completed.setAmount(new BigDecimal("100.00"));
        completed.setInvoiceCategory("NORMAL");
        when(invoiceMapper.selectById(702L)).thenReturn(completed);
        when(invoiceMapper.update(any(), any())).thenReturn(1);

        // 修改金额为 200.00，不会因为已开票报错，并触发额度补扣
        service.adminUpdateInvoice(
                702L, "更新公司", "91110000MA00000010",
                new BigDecimal("200.00"), "技术服务费", "NORMAL", "已开票金额修改", 1L);

        verify(userQuotaService).adjustQuotaForInvoiceAmountChange(
                8L, new BigDecimal("3.00"), 702L, 1L);
    }

    @Test
    void batchInvoiceCreation_withTechCompany_deductsAccurateBatchQuotaAndSetsFields() {
        doAnswer(invocation -> {
            InvoiceBatch batch = invocation.getArgument(0);
            batch.setId(88L);
            return 1;
        }).when(invoiceBatchMapper).insert(any(InvoiceBatch.class));
        when(invoiceMapper.insertBatch(anyList())).thenReturn(2);
        Invoice inv1 = batchInvoice(801L, 88L, 1, "科技公司A", "91110000MA00000088", "100.00");
        inv1.setInvoiceCategory("NORMAL");
        inv1.setSellerCompany("TECH");
        inv1.setFeeRate(new BigDecimal("0.0400"));
        inv1.setDeductedQuota(new BigDecimal("4.00"));

        Invoice inv2 = batchInvoice(802L, 88L, 2, "科技公司B", "91110000MA00000089", "100.00");
        inv2.setInvoiceCategory("VAT_SPECIAL");
        inv2.setSellerCompany("TECH");
        inv2.setFeeRate(new BigDecimal("0.0800"));
        inv2.setDeductedQuota(new BigDecimal("8.00"));
        when(invoiceMapper.selectByBatchId(88L)).thenReturn(List.of(inv1, inv2));

        BatchInvoiceItemRequest item1 = batchItem(1, "科技公司A", "91110000MA00000088", "100.00");
        item1.setSellerCompany("科技主体");
        item1.setInvoiceCategory("NORMAL");

        BatchInvoiceItemRequest item2 = batchItem(2, "科技公司B", "91110000MA00000089", "100.00");
        item2.setSellerCompany("TECH");
        item2.setInvoiceCategory("VAT_SPECIAL");
        item2.setTaxRate("3%");

        service.createInvoicesBatch(8L, "batch-tech-01", List.of(item1, item2));

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<Invoice>> captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(invoiceMapper).insertBatch(captor.capture());
        List<Invoice> captured = captor.getValue();
        assertThat(captured).hasSize(2);

        // 第 1 笔：科技普票免税 100 × (0% + 4%) = 4.00
        assertThat(captured.get(0).getSellerCompany()).isEqualTo("TECH");
        assertThat(captured.get(0).getFeeRate()).isEqualByComparingTo("0.0400");
        assertThat(captured.get(0).getDeductedQuota()).isEqualByComparingTo("4.00");

        // 第 2 笔：科技专票 3% → 100 × (3% + 5%) = 8.00
        assertThat(captured.get(1).getSellerCompany()).isEqualTo("TECH");
        assertThat(captured.get(1).getFeeRate()).isEqualByComparingTo("0.0800");
        assertThat(captured.get(1).getDeductedQuota()).isEqualByComparingTo("8.00");

        // 批量总扣除：4.00 + 8.00 = 12.00
        verify(userQuotaService).deductBatchQuota(8L, new BigDecimal("12.00"), 88L);
    }

    @Test
    void normalizeSellerCompany_supportsChineseAliases() {
        assertThat(service.normalizeSellerCompany("普通主体")).isEqualTo("DEFAULT");
        assertThat(service.normalizeSellerCompany("普通公司")).isEqualTo("DEFAULT");
        assertThat(service.normalizeSellerCompany("科技主体")).isEqualTo("TECH");
        assertThat(service.normalizeSellerCompany("科技公司")).isEqualTo("TECH");
        assertThat(service.normalizeSellerCompany("DEFAULT")).isEqualTo("DEFAULT");
        assertThat(service.normalizeSellerCompany("TECH")).isEqualTo("TECH");
    }

    @Test
    void invoiceResponseFrom_fallsBackToTechRateWhenFieldsNull() {
        Invoice invoice = new Invoice();
        invoice.setId(901L);
        invoice.setCompanyName("测试");
        invoice.setTaxNumber("91110000MA00000001");
        invoice.setAmount(new BigDecimal("100.00"));
        invoice.setInvoiceType("技术服务费");
        invoice.setInvoiceCategory("VAT_SPECIAL");
        invoice.setSellerCompany("TECH");
        invoice.setFeeRate(null);
        invoice.setDeductedQuota(null);
        invoice.setStatus("PENDING");

        InvoiceResponse response = InvoiceResponse.from(invoice);
        assertThat(response.feeRate()).isEqualByComparingTo(new BigDecimal("0.1000"));
        assertThat(response.deductedQuota()).isEqualByComparingTo(new BigDecimal("10.00"));
    }

    @Test
    void feeRateIsTaxRatePlusMarkupForEveryCombination() {
        assertThat(service.calculateFeeRate("NORMAL", "DEFAULT", "EXEMPT")).isEqualByComparingTo("0.03");
        assertThat(service.calculateFeeRate("NORMAL", "DEFAULT", "6%")).isEqualByComparingTo("0.09");
        assertThat(service.calculateFeeRate("NORMAL", "DEFAULT", "13%")).isEqualByComparingTo("0.16");
        assertThat(service.calculateFeeRate("VAT_SPECIAL", "DEFAULT", "6%")).isEqualByComparingTo("0.10");
        assertThat(service.calculateFeeRate("VAT_SPECIAL", "DEFAULT", "13%")).isEqualByComparingTo("0.17");
        assertThat(service.calculateFeeRate("NORMAL", "TECH", "EXEMPT")).isEqualByComparingTo("0.04");
        assertThat(service.calculateFeeRate("NORMAL", "TECH", "5%")).isEqualByComparingTo("0.09");
        assertThat(service.calculateFeeRate("VAT_SPECIAL", "TECH", "1%")).isEqualByComparingTo("0.06");
        assertThat(service.calculateFeeRate("VAT_SPECIAL", "TECH", "3%")).isEqualByComparingTo("0.08");
        assertThat(service.calculateDeductAmount(new BigDecimal("100.00"), "VAT_SPECIAL", "TECH", "1%"))
                .isEqualByComparingTo("6.00");
        // 极小金额四舍五入为 0 时按最低 ¥0.01 扣除
        assertThat(service.calculateDeductAmount(new BigDecimal("0.01"), "NORMAL", "DEFAULT", "EXEMPT"))
                .isEqualByComparingTo("0.01"); // 极小金额最低扣 ¥0.01
    }

    @Test
    void adminUpdateKeepsOriginalDeductionWhenBillingFieldsUnchanged() {
        Invoice legacy = invoice(708L, 8L, "PENDING");
        legacy.setAmount(new BigDecimal("100.00"));
        legacy.setInvoiceCategory("NORMAL");
        legacy.setSellerCompany("DEFAULT");
        legacy.setTaxRate("EXEMPT");
        legacy.setFeeRate(new BigDecimal("0.0300"));
        legacy.setDeductedQuota(new BigDecimal("2.50")); // 历史扣费与当前公式不同
        when(invoiceMapper.selectById(708L)).thenReturn(legacy);
        when(invoiceMapper.update(any(), any())).thenReturn(1);

        // 只改抬头和备注：不重算扣费、不补扣也不退还
        service.adminUpdateInvoice(708L, "新抬头公司", "ABCDEFGHIJKLMNO", new BigDecimal("100.00"), "技术服务费",
                "NORMAL", "DEFAULT", "只改备注", 1L, null, null, "EXEMPT");

        verify(userQuotaService, never()).adjustQuotaForInvoiceAmountChange(any(), any(), any(), any());
    }

    @Test
    void createInvoice_acceptsPairedQuantityAndUnitPriceMatchingAmount() {
        when(invoiceMapper.selectOne(any())).thenReturn(null);
        doAnswer(invocation -> {
            Invoice inv = invocation.getArgument(0);
            inv.setId(501L);
            return 1;
        }).when(invoiceMapper).insert(any(Invoice.class));

        InvoiceResponse response = service.createInvoice(
                8L, "USER", "qty-price-idem-0001",
                "北京科技公司", "91110000MA00000001",
                new BigDecimal("300.00"),
                "技术服务费", "NORMAL", "DEFAULT", "备注",
                "标准版", "项", "EXEMPT",
                3, new BigDecimal("100.00")
        );

        assertThat(response.quantity()).isEqualTo(3);
        assertThat(response.unitPrice()).isEqualByComparingTo("100.00");
        assertThat(response.amount()).isEqualByComparingTo("300.00");
    }

    @Test
    void createInvoice_rejectsHalfPairedOrMismatchedQuantityAndUnitPrice() {
        assertThatThrownBy(() -> service.createInvoice(
                8L, "USER", "qty-only-idem-0001",
                "北京科技公司", "91110000MA00000001",
                new BigDecimal("300.00"),
                "技术服务费", "NORMAL", "DEFAULT", null,
                null, null, "EXEMPT",
                3, null
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("填写数量时单价不能为空");

        assertThatThrownBy(() -> service.createInvoice(
                8L, "USER", "price-only-idem-0001",
                "北京科技公司", "91110000MA00000001",
                new BigDecimal("300.00"),
                "技术服务费", "NORMAL", "DEFAULT", null,
                null, null, "EXEMPT",
                null, new BigDecimal("100.00")
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("填写单价时数量不能为空");

        assertThatThrownBy(() -> service.createInvoice(
                8L, "USER", "mismatch-idem-0001",
                "北京科技公司", "91110000MA00000001",
                new BigDecimal("300.00"),
                "技术服务费", "NORMAL", "DEFAULT", null,
                null, null, "EXEMPT",
                2, new BigDecimal("100.00")
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("开票金额必须等于单价 × 数量");
    }

    @Test
    void createInvoicesBatch_validatesAndPersistsQuantityAndUnitPrice() {
        when(invoiceBatchMapper.selectOne(any())).thenReturn(null);
        doAnswer(invocation -> {
            InvoiceBatch b = invocation.getArgument(0);
            b.setId(99L);
            return 1;
        }).when(invoiceBatchMapper).insert(any(InvoiceBatch.class));
        when(invoiceMapper.insertBatch(anyList())).thenReturn(1);
        when(invoiceMapper.selectByBatchId(99L)).thenReturn(List.of(invoice(701L, 8L, "PENDING")));

        BatchInvoiceItemRequest validItem = new BatchInvoiceItemRequest();
        validItem.setRowNumber(1);
        validItem.setCompanyName("批量公司");
        validItem.setQuantity("4");
        validItem.setUnitPrice("25.50");
        validItem.setAmount("102.00");
        validItem.setInvoiceType("技术服务费");

        service.createInvoicesBatch(8L, "batch-qty-ok-0001", List.of(validItem));

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<Invoice>> captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(invoiceMapper).insertBatch(captor.capture());
        assertThat(captor.getValue().get(0).getQuantity()).isEqualTo(4);
        assertThat(captor.getValue().get(0).getUnitPrice()).isEqualByComparingTo("25.50");

        BatchInvoiceItemRequest badItem = new BatchInvoiceItemRequest();
        badItem.setRowNumber(1);
        badItem.setCompanyName("批量公司");
        badItem.setQuantity("4");
        badItem.setUnitPrice("25.00");
        badItem.setAmount("102.00");
        badItem.setInvoiceType("技术服务费");

        assertThatThrownBy(() -> service.createInvoicesBatch(8L, "batch-qty-bad-0001", List.of(badItem)))
                .isInstanceOf(BatchValidationException.class);
    }

    @Test
    void adminUpdateInvoice_updatesAndClearsQuantityAndUnitPrice() {
        Invoice existing = invoice(601L, 8L, "PENDING");
        existing.setQuantity(2);
        existing.setUnitPrice(new BigDecimal("50.00"));
        existing.setAmount(new BigDecimal("100.00"));
        existing.setDeductedQuota(new BigDecimal("3.00"));
        existing.setFeeRate(new BigDecimal("0.0300"));
        existing.setTaxRate("EXEMPT");
        when(invoiceMapper.selectById(601L)).thenReturn(existing);
        when(invoiceMapper.update(isNull(), any())).thenReturn(1);

        InvoiceResponse cleared = service.adminUpdateInvoice(
                601L, "示例公司", "91110000MA00000001",
                new BigDecimal("150.00"), "技术服务费", "NORMAL", "DEFAULT",
                null, 1L, "", "", "EXEMPT",
                null, null, true
        );
        assertThat(cleared).isNotNull();
        verify(invoiceMapper).update(isNull(), any());
    }
}
