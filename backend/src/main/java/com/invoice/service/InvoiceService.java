package com.invoice.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.invoice.dto.BatchInvoiceItemRequest;
import com.invoice.dto.BatchInvoiceItemResult;
import com.invoice.dto.BatchInvoiceResponse;
import com.invoice.dto.BatchInvoiceRowError;
import com.invoice.dto.InvoiceResponse;
import com.invoice.entity.Invoice;
import com.invoice.entity.InvoiceBatch;
import com.invoice.entity.InvoiceEvent;
import com.invoice.entity.User;
import com.invoice.entity.UserQuotaTransaction;
import com.invoice.exception.BatchValidationException;
import com.invoice.exception.BusinessException;
import com.invoice.mapper.InvoiceBatchMapper;
import com.invoice.mapper.InvoiceMapper;
import com.invoice.mapper.RechargeRequestMapper;
import com.invoice.mapper.SupplierSettlementMapper;
import com.invoice.mapper.UserMapper;
import com.invoice.mapper.UserQuotaMapper;
import com.invoice.mapper.UserQuotaTransactionMapper;
import com.invoice.service.SupplierSettlementService;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class InvoiceService {

    private static final Logger log = LoggerFactory.getLogger(InvoiceService.class);

    private static final long MAX_FILE_SIZE = 10L * 1024 * 1024;
    private static final Pattern DECIMAL_AMOUNT_PATTERN = Pattern.compile("^\\d+(?:\\.\\d{1,2})?$");
    private static final Pattern TAX_RATE_NUMBER_PATTERN = Pattern.compile("^\\d{1,3}(?:\\.\\d{1,4})?$");
    private static final BigDecimal MIN_INVOICE_AMOUNT = new BigDecimal("0.01");
    private static final BigDecimal MAX_INVOICE_AMOUNT = new BigDecimal("9999999999.99");
    private static final int MAX_SPECIFICATION_LENGTH = 100;
    private static final int MAX_UNIT_LENGTH = 20;
    public static final String FIXED_INVOICE_TYPE = "技术服务费";
    public static final Set<String> ALLOWED_INVOICE_TYPES = Set.of("技术服务费", "AI订阅服务费", "计算服务费", "研发和技术服务", "信息系统服务", "AI算力", "网络技术服务", "资料打印服务费");
    public static final Set<String> ALLOWED_INVOICE_CATEGORIES = Set.of("NORMAL", "VAT_SPECIAL");
    public static final Set<String> ALLOWED_SELLER_COMPANIES = Set.of("DEFAULT", "TECH");
    /**
     * 税率 / 是否免税：EXEMPT-免税（普票默认），或 1%~13% 的整数税率。
     * 可选范围由「出票主体 + 发票票种」决定，见 {@link #allowedTaxRates(String, String)}；专票不支持免税。
     */
    public static final String DEFAULT_TAX_RATE = "EXEMPT";
    public static final int MIN_TAX_RATE_PERCENT = 1;
    public static final int MAX_TAX_RATE_PERCENT = 13;
    public static final Set<String> ALLOWED_TAX_RATES = buildAllowedTaxRates();
    public static final String VAT_SPECIAL_TAX_RATE_REQUIRED_MESSAGE = "专票必须选择税率，不支持免税";
    /** 单张发票最低扣除金额（元） */
    private static final BigDecimal MIN_DEDUCT_AMOUNT = new BigDecimal("0.01");

    private final InvoiceMapper invoiceMapper;
    private final InvoiceBatchMapper invoiceBatchMapper;
    private final UserQuotaService userQuotaService;
    private final UserMapper userMapper;
    private final UserQuotaMapper userQuotaMapper;
    private final RechargeRequestMapper rechargeRequestMapper;
    private final SupplierSettlementService supplierSettlementService;
    private final UserQuotaTransactionMapper userQuotaTransactionMapper;
    private final SupplierSettlementMapper supplierSettlementMapper;
    private final Path uploadRoot;
    private InvoiceEventService invoiceEventService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setInvoiceEventService(InvoiceEventService invoiceEventService) {
        this.invoiceEventService = invoiceEventService;
    }

    /** 数据看板的盖章业务统计（可选依赖，未注入时盖章统计为空） */
    private com.invoice.mapper.SealDocumentMapper sealDocumentMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setSealDocumentMapper(com.invoice.mapper.SealDocumentMapper sealDocumentMapper) {
        this.sealDocumentMapper = sealDocumentMapper;
    }

    @Value("${file.image.max-width:8000}")
    private int maxImageWidth = 8000;

    @Value("${file.image.max-height:8000}")
    private int maxImageHeight = 8000;

    @Value("${file.image.max-pixels:30000000}")
    private long maxImagePixels = 30_000_000L;

    @Value("${app.invoice.batch.max-items:100}")
    private int maxBatchItems = 100;

    public InvoiceService(InvoiceMapper invoiceMapper, InvoiceBatchMapper invoiceBatchMapper,
                          UserQuotaService userQuotaService, UserMapper userMapper,
                          UserQuotaMapper userQuotaMapper, RechargeRequestMapper rechargeRequestMapper,
                          SupplierSettlementService supplierSettlementService,
                          @Value("${file.upload-path}") String uploadDirectory) {
        this(invoiceMapper, invoiceBatchMapper, userQuotaService, userMapper, userQuotaMapper,
                rechargeRequestMapper, supplierSettlementService, null, null, uploadDirectory);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public InvoiceService(InvoiceMapper invoiceMapper, InvoiceBatchMapper invoiceBatchMapper,
                          UserQuotaService userQuotaService, UserMapper userMapper,
                          UserQuotaMapper userQuotaMapper, RechargeRequestMapper rechargeRequestMapper,
                          SupplierSettlementService supplierSettlementService,
                          @org.springframework.beans.factory.annotation.Autowired(required = false) UserQuotaTransactionMapper userQuotaTransactionMapper,
                          @org.springframework.beans.factory.annotation.Autowired(required = false) SupplierSettlementMapper supplierSettlementMapper,
                          @Value("${file.upload-path}") String uploadDirectory) {
        this.invoiceMapper = invoiceMapper;
        this.invoiceBatchMapper = invoiceBatchMapper;
        this.userQuotaService = userQuotaService;
        this.userMapper = userMapper;
        this.userQuotaMapper = userQuotaMapper;
        this.rechargeRequestMapper = rechargeRequestMapper;
        this.supplierSettlementService = supplierSettlementService;
        this.userQuotaTransactionMapper = userQuotaTransactionMapper;
        this.supplierSettlementMapper = supplierSettlementMapper;
        this.uploadRoot = Path.of(uploadDirectory).toAbsolutePath().normalize();
    }

    @PostConstruct
    public void initializeUploadDirectory() {
        try {
            Files.createDirectories(uploadRoot);
        } catch (IOException exception) {
            throw new IllegalStateException("无法创建发票上传目录", exception);
        }
    }

    public Long resolveEffectiveUserId(Long operatorUserId, String operatorRole) {
        if ("ADMIN".equals(operatorRole)) {
            User defaultUser = userMapper.selectOne(new LambdaQueryWrapper<User>()
                    .eq(User::getUsername, "user")
                    .eq(User::getDeleted, 0));
            if (defaultUser != null) {
                return defaultUser.getId();
            }
            User fallbackUser = userMapper.selectOne(new LambdaQueryWrapper<User>()
                    .eq(User::getRole, "USER")
                    .eq(User::getDeleted, 0)
                    .last("LIMIT 1"));
            if (fallbackUser != null) {
                return fallbackUser.getId();
            }
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40004, "系统未找到用于扣除额度的普通用户(user)");
        }
        return operatorUserId;
    }

    @Transactional
    public InvoiceResponse createInvoice(Long userId, String idempotencyKey, String companyName,
                                         String taxNumber, BigDecimal amount,
                                         String invoiceType, String remark) {
        return createInvoice(userId, "USER", idempotencyKey, companyName, taxNumber, amount, invoiceType, "NORMAL", remark);
    }

    @Transactional
    public InvoiceResponse createInvoice(Long userId, String idempotencyKey, String companyName,
                                         String taxNumber, BigDecimal amount,
                                         String invoiceType, String invoiceCategory, String remark) {
        return createInvoice(userId, "USER", idempotencyKey, companyName, taxNumber, amount, invoiceType, invoiceCategory, "DEFAULT", remark);
    }

    @Transactional
    public InvoiceResponse createInvoice(Long userId, String idempotencyKey, String companyName,
                                         String taxNumber, BigDecimal amount,
                                         String invoiceType, String invoiceCategory, String sellerCompany, String remark) {
        return createInvoice(userId, "USER", idempotencyKey, companyName, taxNumber, amount, invoiceType, invoiceCategory, sellerCompany, remark);
    }

    @Transactional
    public InvoiceResponse createInvoice(Long operatorUserId, String operatorRole, String idempotencyKey,
                                         String companyName, String taxNumber, BigDecimal amount,
                                         String invoiceType, String invoiceCategory, String remark) {
        return createInvoice(operatorUserId, operatorRole, idempotencyKey, companyName, taxNumber, amount, invoiceType, invoiceCategory, "DEFAULT", remark);
    }

    @Transactional
    public InvoiceResponse createInvoice(Long operatorUserId, String operatorRole, String idempotencyKey,
                                         String companyName, String taxNumber, BigDecimal amount,
                                         String invoiceType, String invoiceCategory, String sellerCompany, String remark) {
        return createInvoice(operatorUserId, operatorRole, idempotencyKey, companyName, taxNumber, amount,
                invoiceType, invoiceCategory, sellerCompany, remark, null, null);
    }

    @Transactional
    public InvoiceResponse createInvoice(Long userId, String idempotencyKey, String companyName,
                                         String taxNumber, BigDecimal amount,
                                         String invoiceType, String invoiceCategory, String sellerCompany, String remark,
                                         String specification, String unit) {
        return createInvoice(userId, "USER", idempotencyKey, companyName, taxNumber, amount,
                invoiceType, invoiceCategory, sellerCompany, remark, specification, unit);
    }

    @Transactional
    public InvoiceResponse createInvoice(Long userId, String idempotencyKey, String companyName,
                                         String taxNumber, BigDecimal amount,
                                         String invoiceType, String invoiceCategory, String sellerCompany, String remark,
                                         String specification, String unit, String taxRate) {
        return createInvoice(userId, "USER", idempotencyKey, companyName, taxNumber, amount,
                invoiceType, invoiceCategory, sellerCompany, remark, specification, unit, taxRate);
    }

    @Transactional
    public InvoiceResponse createInvoice(Long operatorUserId, String operatorRole, String idempotencyKey,
                                         String companyName, String taxNumber, BigDecimal amount,
                                         String invoiceType, String invoiceCategory, String sellerCompany, String remark,
                                         String specification, String unit) {
        return createInvoice(operatorUserId, operatorRole, idempotencyKey, companyName, taxNumber, amount,
                invoiceType, invoiceCategory, sellerCompany, remark, specification, unit, null);
    }

    @Transactional
    public InvoiceResponse createInvoice(Long operatorUserId, String operatorRole, String idempotencyKey,
                                         String companyName, String taxNumber, BigDecimal amount,
                                         String invoiceType, String invoiceCategory, String sellerCompany, String remark,
                                         String specification, String unit, String taxRate) {
        return createInvoice(operatorUserId, operatorRole, idempotencyKey, companyName, taxNumber, amount,
                invoiceType, invoiceCategory, sellerCompany, remark, specification, unit, taxRate, null, null);
    }

    @Transactional
    public InvoiceResponse createInvoice(Long operatorUserId, String operatorRole, String idempotencyKey,
                                         String companyName, String taxNumber, BigDecimal amount,
                                         String invoiceType, String invoiceCategory, String sellerCompany, String remark,
                                         String specification, String unit, String taxRate,
                                         Integer quantity, BigDecimal unitPrice) {
        Long effectiveUserId = resolveEffectiveUserId(operatorUserId, operatorRole);
        boolean isAdmin = "ADMIN".equals(operatorRole);

        String normalizedCompanyName = normalizeCompanyName(companyName);
        String normalizedTaxNumber = normalizeTaxNumber(taxNumber);
        String normalizedSpecification = normalizeOptionalText(specification);
        String normalizedUnit = normalizeOptionalText(unit);
        String normalizedInvoiceType = normalizeInvoiceType(invoiceType);
        String normalizedInvoiceCategory = normalizeInvoiceCategory(invoiceCategory);
        String normalizedSellerCompany = normalizeSellerCompany(sellerCompany);
        String normalizedTaxRate = normalizeTaxRate(taxRate);
        validateSingleInvoice(normalizedCompanyName, normalizedTaxNumber, amount, normalizedInvoiceType, normalizedInvoiceCategory, normalizedSellerCompany);
        validateSpecificationAndUnit(normalizedSpecification, normalizedUnit);
        validatePricingPairAndAmountOrThrow(quantity, unitPrice, amount);
        validateTaxRateOrThrow(normalizedTaxRate, normalizedSellerCompany, normalizedInvoiceCategory);
        BigDecimal normalizedAmount = normalizeAmount(amount);
        BigDecimal normalizedUnitPrice = normalizeUnitPrice(unitPrice);
        BigDecimal deductAmount = calculateDeductAmount(normalizedAmount, normalizedInvoiceCategory, normalizedSellerCompany, normalizedTaxRate);
        BigDecimal feeRate = calculateFeeRate(normalizedInvoiceCategory, normalizedSellerCompany, normalizedTaxRate);

        Invoice existing = findByIdempotencyKey(effectiveUserId, idempotencyKey);
        if (existing != null) {
            return validateRepeatedRequest(
                    existing, normalizedCompanyName, normalizedTaxNumber, normalizedSpecification, normalizedUnit,
                    quantity, normalizedUnitPrice,
                    normalizedAmount, normalizedInvoiceType, normalizedInvoiceCategory, normalizedSellerCompany,
                    normalizedTaxRate);
        }

        Invoice invoice = new Invoice();
        invoice.setCompanyName(normalizedCompanyName);
        invoice.setTaxNumber(normalizedTaxNumber);
        invoice.setSpecification(normalizedSpecification);
        invoice.setUnit(normalizedUnit);
        invoice.setQuantity(quantity);
        invoice.setUnitPrice(normalizedUnitPrice);
        invoice.setAmount(normalizedAmount);
        invoice.setInvoiceType(normalizedInvoiceType);
        invoice.setInvoiceCategory(normalizedInvoiceCategory);
        invoice.setSellerCompany(normalizedSellerCompany);
        invoice.setTaxRate(normalizedTaxRate);
        invoice.setFeeRate(feeRate);
        invoice.setDeductedQuota(deductAmount);
        invoice.setRemark(remark == null ? null : remark.trim());
        invoice.setStatus("PENDING");
        invoice.setIsProcessed(false);
        invoice.setSubmissionType("MANUAL");  // 标记为手动提交
        invoice.setUserId(effectiveUserId);
        invoice.setIdempotencyKey(idempotencyKey);

        try {
            invoiceMapper.insert(invoice);
            // 插入发票成功后扣除金额并关联发票ID（在流水中写明扣费公式）
            String feeDescription = describeFee(normalizedSellerCompany, normalizedInvoiceCategory, normalizedTaxRate);
            UserQuotaTransaction deductTx;
            if (isAdmin) {
                deductTx = userQuotaService.deductQuota(effectiveUserId, deductAmount, invoice.getId(),
                        "开票扣除 (管理员代提交, " + feeDescription + ")", operatorUserId, "ADMIN");
            } else {
                deductTx = userQuotaService.deductQuota(effectiveUserId, deductAmount, invoice.getId(),
                        "开票扣除 (" + feeDescription + ")");
            }
            recordSubmission(invoice, isAdmin ? "ADMIN" : "USER", operatorUserId,
                    isAdmin ? "管理员代提交" : "网页提交", deductAmount, deductTx);
            return InvoiceResponse.from(invoice);
        } catch (DuplicateKeyException exception) {
            Invoice concurrentlyCreated = findByIdempotencyKey(effectiveUserId, idempotencyKey);
            if (concurrentlyCreated == null) {
                throw exception;
            }
            return validateRepeatedRequest(
                    concurrentlyCreated, normalizedCompanyName, normalizedTaxNumber, normalizedSpecification, normalizedUnit,
                    quantity, normalizedUnitPrice,
                    normalizedAmount, normalizedInvoiceType, normalizedInvoiceCategory, normalizedSellerCompany,
                    normalizedTaxRate);
        }
    }

    /**
     * OpenAPI 开放接口：创建单条发票申请
     */
    @Transactional
    public com.invoice.dto.OpenInvoiceResponse createOpenInvoice(
            Long userId, String outTradeNo, String idempotencyKey,
            String companyName, String taxNumber, BigDecimal amount,
            String invoiceType, String remark) {
        return createOpenInvoice(userId, outTradeNo, idempotencyKey, companyName, taxNumber, amount, invoiceType, "NORMAL", remark);
    }

    @Transactional
    public com.invoice.dto.OpenInvoiceResponse createOpenInvoice(
            Long userId, String outTradeNo, String idempotencyKey,
            String companyName, String taxNumber, BigDecimal amount,
            String invoiceType, String invoiceCategory, String remark) {
        return createOpenInvoice(userId, outTradeNo, idempotencyKey, companyName, taxNumber, amount, invoiceType, invoiceCategory, "DEFAULT", remark);
    }

    @Transactional
    public com.invoice.dto.OpenInvoiceResponse createOpenInvoice(
            Long userId, String outTradeNo, String idempotencyKey,
            String companyName, String taxNumber, BigDecimal amount,
            String invoiceType, String invoiceCategory, String sellerCompany, String remark) {
        return createOpenInvoice(userId, outTradeNo, idempotencyKey, companyName, taxNumber, amount,
                invoiceType, invoiceCategory, sellerCompany, remark, null, null);
    }

    @Transactional
    public com.invoice.dto.OpenInvoiceResponse createOpenInvoice(
            Long userId, String outTradeNo, String idempotencyKey,
            String companyName, String taxNumber, BigDecimal amount,
            String invoiceType, String invoiceCategory, String sellerCompany, String remark,
            String specification, String unit) {
        return createOpenInvoice(userId, outTradeNo, idempotencyKey, companyName, taxNumber, amount,
                invoiceType, invoiceCategory, sellerCompany, remark, specification, unit, null);
    }

    @Transactional
    public com.invoice.dto.OpenInvoiceResponse createOpenInvoice(
            Long userId, String outTradeNo, String idempotencyKey,
            String companyName, String taxNumber, BigDecimal amount,
            String invoiceType, String invoiceCategory, String sellerCompany, String remark,
            String specification, String unit, String taxRate) {
        return createOpenInvoice(userId, outTradeNo, idempotencyKey, companyName, taxNumber, amount,
                invoiceType, invoiceCategory, sellerCompany, remark, specification, unit, taxRate, null, null);
    }

    @Transactional
    public com.invoice.dto.OpenInvoiceResponse createOpenInvoice(
            Long userId, String outTradeNo, String idempotencyKey,
            String companyName, String taxNumber, BigDecimal amount,
            String invoiceType, String invoiceCategory, String sellerCompany, String remark,
            String specification, String unit, String taxRate,
            Integer quantity, BigDecimal unitPrice) {
        String normalizedOutTradeNo = (outTradeNo != null && !outTradeNo.isBlank()) ? outTradeNo.trim() : null;
        String normalizedCompanyName = normalizeCompanyName(companyName);
        String normalizedTaxNumber = normalizeTaxNumber(taxNumber);
        String normalizedSpecification = normalizeOptionalText(specification);
        String normalizedUnit = normalizeOptionalText(unit);
        String normalizedInvoiceType = normalizeInvoiceType(invoiceType);
        String normalizedInvoiceCategory = normalizeInvoiceCategory(invoiceCategory);
        String normalizedSellerCompany = normalizeSellerCompany(sellerCompany);
        String normalizedTaxRate = normalizeTaxRate(taxRate);
        validateSingleInvoice(normalizedCompanyName, normalizedTaxNumber, amount, normalizedInvoiceType, normalizedInvoiceCategory, normalizedSellerCompany);
        validateSpecificationAndUnit(normalizedSpecification, normalizedUnit);
        validatePricingPairAndAmountOrThrow(quantity, unitPrice, amount);
        validateTaxRateOrThrow(normalizedTaxRate, normalizedSellerCompany, normalizedInvoiceCategory);
        BigDecimal normalizedAmount = normalizeAmount(amount);
        BigDecimal normalizedUnitPrice = normalizeUnitPrice(unitPrice);
        BigDecimal deductAmount = calculateDeductAmount(normalizedAmount, normalizedInvoiceCategory, normalizedSellerCompany, normalizedTaxRate);
        BigDecimal feeRate = calculateFeeRate(normalizedInvoiceCategory, normalizedSellerCompany, normalizedTaxRate);

        // 1. 如果传了 outTradeNo，先检查 outTradeNo 幂等
        if (normalizedOutTradeNo != null) {
            Invoice existingByOutTradeNo = findByOutTradeNo(userId, normalizedOutTradeNo);
            if (existingByOutTradeNo != null) {
                validateRepeatedRequest(
                        existingByOutTradeNo, normalizedCompanyName, normalizedTaxNumber, normalizedSpecification, normalizedUnit,
                        quantity, normalizedUnitPrice,
                        normalizedAmount, normalizedInvoiceType, normalizedInvoiceCategory, normalizedSellerCompany,
                        normalizedTaxRate);
                return com.invoice.dto.OpenInvoiceResponse.from(existingByOutTradeNo, uploadRoot);
            }
        }

        // 2. 如果传了 idempotencyKey，检查 idempotencyKey 幂等
        String finalIdempotencyKey = idempotencyKey != null && !idempotencyKey.isBlank()
                ? idempotencyKey.trim()
                : (normalizedOutTradeNo != null ? ("open_" + normalizedOutTradeNo) : ("open_" + UUID.randomUUID().toString().replace("-", "")));

        Invoice existingByKey = findByIdempotencyKey(userId, finalIdempotencyKey);
        if (existingByKey != null) {
            validateRepeatedRequest(
                    existingByKey, normalizedCompanyName, normalizedTaxNumber, normalizedSpecification, normalizedUnit,
                    quantity, normalizedUnitPrice,
                    normalizedAmount, normalizedInvoiceType, normalizedInvoiceCategory, normalizedSellerCompany,
                    normalizedTaxRate);
            return com.invoice.dto.OpenInvoiceResponse.from(existingByKey, uploadRoot);
        }

        Invoice invoice = new Invoice();
        invoice.setCompanyName(normalizedCompanyName);
        invoice.setTaxNumber(normalizedTaxNumber);
        invoice.setSpecification(normalizedSpecification);
        invoice.setUnit(normalizedUnit);
        invoice.setQuantity(quantity);
        invoice.setUnitPrice(normalizedUnitPrice);
        invoice.setAmount(normalizedAmount);
        invoice.setInvoiceType(normalizedInvoiceType);
        invoice.setInvoiceCategory(normalizedInvoiceCategory);
        invoice.setSellerCompany(normalizedSellerCompany);
        invoice.setTaxRate(normalizedTaxRate);
        invoice.setFeeRate(feeRate);
        invoice.setDeductedQuota(deductAmount);
        invoice.setRemark(remark == null ? null : remark.trim());
        invoice.setOutTradeNo(normalizedOutTradeNo);
        invoice.setStatus("PENDING");
        invoice.setIsProcessed(false);
        invoice.setSubmissionType("API");  // 标记为API提交
        invoice.setUserId(userId);
        invoice.setIdempotencyKey(finalIdempotencyKey);

        try {
            invoiceMapper.insert(invoice);
            // 插入发票成功后扣除金额并关联发票ID（在流水中写明扣费公式）
            UserQuotaTransaction deductTx = userQuotaService.deductQuota(userId, deductAmount, invoice.getId(),
                    "API开票扣除 (" + describeFee(normalizedSellerCompany, normalizedInvoiceCategory, normalizedTaxRate) + ")");
            recordSubmission(invoice, "API", userId,
                    normalizedOutTradeNo != null ? "OpenAPI 提交（商户单号 " + normalizedOutTradeNo + "）" : "OpenAPI 提交",
                    deductAmount, deductTx);
            return com.invoice.dto.OpenInvoiceResponse.from(invoice, uploadRoot);
        } catch (DuplicateKeyException exception) {
            if (normalizedOutTradeNo != null) {
                Invoice concurrentlyCreated = findByOutTradeNo(userId, normalizedOutTradeNo);
                if (concurrentlyCreated != null) {
                    return com.invoice.dto.OpenInvoiceResponse.from(concurrentlyCreated, uploadRoot);
                }
            }
            Invoice concurrentlyCreated = findByIdempotencyKey(userId, finalIdempotencyKey);
            if (concurrentlyCreated != null) {
                return com.invoice.dto.OpenInvoiceResponse.from(concurrentlyCreated, uploadRoot);
            }
            throw exception;
        }
    }

        public com.invoice.dto.OpenInvoiceResponse getOpenInvoiceById(Long userId, Long invoiceId) {
        Invoice invoice = requireInvoice(invoiceId);
        if (!Objects.equals(invoice.getUserId(), userId)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, 40401, "发票申请不存在");
        }
        return com.invoice.dto.OpenInvoiceResponse.from(invoice, uploadRoot);
    }

    public com.invoice.dto.OpenInvoiceResponse getOpenInvoiceByOutTradeNo(Long userId, String outTradeNo) {
        if (outTradeNo == null || outTradeNo.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40001, "外部订单号不能为空");
        }
        Invoice invoice = findByOutTradeNo(userId, outTradeNo.trim());
        if (invoice == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, 40401, "发票申请不存在");
        }
        return com.invoice.dto.OpenInvoiceResponse.from(invoice, uploadRoot);
    }

    @Transactional
    public com.invoice.dto.OpenInvoiceResponse cancelOpenInvoice(Long userId, Long invoiceId) {
        cancelInvoice(invoiceId, userId, false, "API");
        Invoice cancelled = requireInvoice(invoiceId);
        return com.invoice.dto.OpenInvoiceResponse.from(cancelled, uploadRoot);
    }

    @Transactional
    public com.invoice.dto.OpenInvoiceResponse cancelOpenInvoiceByOutTradeNo(Long userId, String outTradeNo) {
        if (outTradeNo == null || outTradeNo.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40001, "外部订单号不能为空");
        }
        Invoice invoice = findByOutTradeNo(userId, outTradeNo.trim());
        if (invoice == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, 40401, "发票申请不存在");
        }
        return cancelOpenInvoice(userId, invoice.getId());
    }

    public Invoice findByOutTradeNo(Long userId, String outTradeNo) {
        if (outTradeNo == null || outTradeNo.isBlank()) {
            return null;
        }
        LambdaQueryWrapper<Invoice> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Invoice::getUserId, userId)
                .eq(Invoice::getOutTradeNo, outTradeNo.trim());
        return invoiceMapper.selectOne(wrapper);
    }

    /**
     * 标准化公司名称：去除首尾空白
     */
    private String normalizeCompanyName(String companyName) {
        return companyName == null ? "" : companyName.trim();
    }

    /**
     * 标准化税号：去除首尾空白并转大写，空值返回 null
     */
    private String normalizeTaxNumber(String taxNumber) {
        if (taxNumber == null) {
            return null;
        }
        String trimmed = taxNumber.trim();
        return trimmed.isEmpty() ? null : trimmed.toUpperCase(Locale.ROOT);
    }

    /**
     * 标准化选填文本（规格型号、单位）：去除首尾空白，空值返回 null
     */
    private String normalizeOptionalText(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 校验规格型号，返回错误信息或 null（选填，最长 100 字符）
     */
    private String validateSpecification(String specification) {
        if (specification != null && specification.length() > MAX_SPECIFICATION_LENGTH) {
            return "规格型号不能超过 " + MAX_SPECIFICATION_LENGTH + " 个字符";
        }
        return null;
    }

    /**
     * 校验单位，返回错误信息或 null（选填，最长 20 字符）
     */
    private String validateUnit(String unit) {
        if (unit != null && unit.length() > MAX_UNIT_LENGTH) {
            return "单位不能超过 " + MAX_UNIT_LENGTH + " 个字符";
        }
        return null;
    }

    private void validateSpecificationAndUnit(String specification, String unit) {
        String validationMessage = validateSpecification(specification);
        if (validationMessage == null) {
            validationMessage = validateUnit(unit);
        }
        if (validationMessage != null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, validationMessage);
        }
    }

    private String validateQuantity(Integer quantity) {
        if (quantity != null && quantity < 1) {
            return "数量必须为大于等于 1 的整数";
        }
        return null;
    }

    private String validateUnitPrice(BigDecimal unitPrice) {
        if (unitPrice == null) {
            return null;
        }
        if (unitPrice.compareTo(MIN_INVOICE_AMOUNT) < 0) {
            return "单价必须大于等于 0.01";
        }
        if (unitPrice.scale() > 2) {
            return "单价最多 2 位小数";
        }
        if (Math.max(0, unitPrice.precision() - unitPrice.scale()) > 10) {
            return "单价最多 10 位整数";
        }
        return null;
    }

    private String validatePricingPairAndAmount(Integer quantity, BigDecimal unitPrice, BigDecimal amount) {
        String validationMessage = validateQuantity(quantity);
        if (validationMessage == null) {
            validationMessage = validateUnitPrice(unitPrice);
        }
        if (validationMessage != null) {
            return validationMessage;
        }
        if ((quantity == null) != (unitPrice == null)) {
            return quantity == null ? "填写单价时数量不能为空" : "填写数量时单价不能为空";
        }
        if (quantity != null && unitPrice != null && amount != null) {
            BigDecimal expectedAmount = unitPrice.multiply(BigDecimal.valueOf(quantity))
                    .setScale(2, RoundingMode.UNNECESSARY);
            if (expectedAmount.compareTo(MAX_INVOICE_AMOUNT) > 0) {
                return "单价乘以数量不能超过 9999999999.99";
            }
            if (amount.compareTo(expectedAmount) != 0) {
                return "开票金额必须等于单价 × 数量（¥" + expectedAmount.toPlainString() + "）";
            }
        }
        return null;
    }

    private void validatePricingPairAndAmountOrThrow(Integer quantity, BigDecimal unitPrice, BigDecimal amount) {
        String validationMessage = validatePricingPairAndAmount(quantity, unitPrice, amount);
        if (validationMessage != null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, validationMessage);
        }
    }

    private BigDecimal normalizeUnitPrice(BigDecimal unitPrice) {
        return unitPrice == null ? null : unitPrice.setScale(2, RoundingMode.UNNECESSARY);
    }

    /**
     * 标准化开票类型：去除首尾空白
     */
    private String normalizeInvoiceType(String invoiceType) {
        return invoiceType == null ? "" : invoiceType.trim();
    }

    /**
     * 标准化发票票种：去除空白并转大写，支持常见中文别名（普票/专票），空值默认 NORMAL
     */
    private String normalizeInvoiceCategory(String invoiceCategory) {
        if (invoiceCategory == null || invoiceCategory.isBlank()) {
            return "NORMAL";
        }
        String trimmed = invoiceCategory.trim();
        if ("普票".equals(trimmed) || "普通发票".equals(trimmed) || "增值税普通发票".equals(trimmed)) {
            return "NORMAL";
        }
        if ("专票".equals(trimmed) || "专用发票".equals(trimmed) || "增值税专用发票".equals(trimmed)) {
            return "VAT_SPECIAL";
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    /**
     * 标准化出票主体公司：空值默认 DEFAULT，支持中文别名
     */
    public String normalizeSellerCompany(String sellerCompany) {
        if (sellerCompany == null || sellerCompany.isBlank()) {
            return "DEFAULT";
        }
        String trimmed = sellerCompany.trim();
        if ("普通公司".equals(trimmed) || "普通主体".equals(trimmed) || "标准公司".equals(trimmed) || "现有公司".equals(trimmed) || "DEFAULT".equalsIgnoreCase(trimmed)) {
            return "DEFAULT";
        }
        if ("科技公司".equals(trimmed) || "科技主体".equals(trimmed) || "TECH".equalsIgnoreCase(trimmed)) {
            return "TECH";
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    public String validateSellerCompany(String sellerCompany) {
        if (sellerCompany == null || sellerCompany.isEmpty()) {
            return "出票主体不能为空";
        }
        if (!ALLOWED_SELLER_COMPANIES.contains(sellerCompany)) {
            return "出票主体不支持，仅支持普通公司(DEFAULT)或科技公司(TECH)";
        }
        return null;
    }

    private static Set<String> buildAllowedTaxRates() {
        Set<String> rates = new LinkedHashSet<>();
        rates.add(DEFAULT_TAX_RATE);
        rates.addAll(percentRange(MIN_TAX_RATE_PERCENT, MAX_TAX_RATE_PERCENT));
        return Collections.unmodifiableSet(rates);
    }

    private static List<String> percentRange(int from, int to) {
        List<String> rates = new ArrayList<>();
        for (int percent = from; percent <= to; percent++) {
            rates.add(percent + "%");
        }
        return rates;
    }

    /**
     * 出票主体 + 发票票种下的可选税率：
     * 普通公司普票：免税、6%~13%；普通公司专票：6%~13%；
     * 科技公司普票：免税、1%~5%；科技公司专票：1%、3%
     */
    public static List<String> allowedTaxRates(String sellerCompany, String invoiceCategory) {
        boolean tech = "TECH".equals(sellerCompany);
        boolean vatSpecial = "VAT_SPECIAL".equals(invoiceCategory);
        List<String> rates = new ArrayList<>();
        if (!vatSpecial) {
            rates.add(DEFAULT_TAX_RATE);
        }
        rates.addAll(tech ? (vatSpecial ? List.of("1%", "3%") : percentRange(1, 5)) : percentRange(6, 13));
        return rates;
    }

    /**
     * 标准化税率：空值默认 EXEMPT（免税），支持中文与数字别名（免税 / 7 / 0.07 / 7% / 全角％ 等）；
     * 无法识别的值原样（大写）返回，由校验环节报错
     */
    public String normalizeTaxRate(String taxRate) {
        return normalizeTaxRateValue(taxRate);
    }

    public static String normalizeTaxRateValue(String taxRate) {
        if (taxRate == null || taxRate.isBlank()) {
            return DEFAULT_TAX_RATE;
        }
        String trimmed = taxRate.trim().replace("％", "%").replace(" ", "");
        if ("免税".equals(trimmed) || "EXEMPT".equalsIgnoreCase(trimmed)) {
            return DEFAULT_TAX_RATE;
        }
        boolean hasPercent = trimmed.endsWith("%");
        String number = hasPercent ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
        if (TAX_RATE_NUMBER_PATTERN.matcher(number).matches()) {
            BigDecimal value = new BigDecimal(number);
            // 带 % 或 ≥1 视为百分数；小于 1 的小数视为比例（0.07 → 7%）
            BigDecimal percent = hasPercent || value.compareTo(BigDecimal.ONE) >= 0
                    ? value : value.movePointRight(2);
            try {
                int intPercent = percent.stripTrailingZeros().intValueExact();
                if (intPercent >= MIN_TAX_RATE_PERCENT && intPercent <= MAX_TAX_RATE_PERCENT) {
                    return intPercent + "%";
                }
            } catch (ArithmeticException ignored) {
                // 非整数税率，交由校验报错
            }
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }

    /**
     * 校验税率取值本身，返回错误信息或 null
     */
    public String validateTaxRate(String taxRate) {
        return validateTaxRateValue(taxRate);
    }

    public static String validateTaxRateValue(String taxRate) {
        if (taxRate == null || !ALLOWED_TAX_RATES.contains(taxRate)) {
            return "税率不支持，仅支持 EXEMPT（免税）或 1%~13% 的整数税率";
        }
        return null;
    }

    /**
     * 校验税率与「出票主体 + 发票票种」的组合，返回错误信息或 null。专票不支持免税，必须选择税率。
     */
    public String validateTaxRate(String taxRate, String sellerCompany, String invoiceCategory) {
        return validateTaxRateValue(taxRate, sellerCompany, invoiceCategory);
    }

    public static String validateTaxRateValue(String taxRate, String sellerCompany, String invoiceCategory) {
        String validationMessage = validateTaxRateValue(taxRate);
        if (validationMessage != null) {
            return validationMessage;
        }
        boolean vatSpecial = "VAT_SPECIAL".equals(invoiceCategory);
        if (vatSpecial && DEFAULT_TAX_RATE.equals(taxRate)) {
            return VAT_SPECIAL_TAX_RATE_REQUIRED_MESSAGE;
        }
        List<String> allowed = allowedTaxRates(sellerCompany, invoiceCategory);
        if (!allowed.contains(taxRate)) {
            List<String> percents = allowed.stream().filter(rate -> !DEFAULT_TAX_RATE.equals(rate)).toList();
            return ("TECH".equals(sellerCompany) ? "科技公司" : "普通公司") + (vatSpecial ? "专票" : "普票")
                    + "仅支持" + (vatSpecial ? " " : "免税、")
                    + formatRateList(percents);
        }
        return null;
    }

    /**
     * 税率列表描述：连续区间写作「6%~13%」，不连续时逐个列出「1%、3%」
     */
    private static String formatRateList(List<String> rates) {
        boolean contiguous = rates.size() > 2;
        for (int i = 1; contiguous && i < rates.size(); i++) {
            contiguous = taxRatePercent(rates.get(i)) == taxRatePercent(rates.get(i - 1)) + 1;
        }
        return contiguous ? rates.get(0) + "~" + rates.get(rates.size() - 1) : String.join("、", rates);
    }

    private void validateTaxRateOrThrow(String taxRate, String sellerCompany, String invoiceCategory) {
        String validationMessage = validateTaxRate(taxRate, sellerCompany, invoiceCategory);
        if (validationMessage != null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, validationMessage);
        }
    }

    /**
     * 扣费加点（百分点）：普通公司普票 +3，普通公司专票 +4，科技公司普票 +4，科技公司专票 +5
     */
    public static int feeMarkupPercent(String sellerCompany, String invoiceCategory) {
        boolean tech = "TECH".equals(sellerCompany);
        boolean vatSpecial = "VAT_SPECIAL".equals(invoiceCategory);
        if (tech) {
            return vatSpecial ? 5 : 4;
        }
        return vatSpecial ? 4 : 3;
    }

    /**
     * 已标准化税率的百分数：免税（EXEMPT / 空）记为 0，"9%" 记为 9
     */
    public static int taxRatePercent(String taxRate) {
        if (taxRate == null || taxRate.isBlank() || DEFAULT_TAX_RATE.equals(taxRate)) {
            return 0;
        }
        String number = taxRate.endsWith("%") ? taxRate.substring(0, taxRate.length() - 1) : taxRate;
        try {
            return Integer.parseInt(number.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("无法识别的税率：" + taxRate, exception);
        }
    }

    /**
     * 扣除费率 = 税率 + 加点（免税按 0% 计）。例如普通公司普票 6% → 9%（返回 0.0900）
     */
    public BigDecimal calculateFeeRate(String invoiceCategory, String sellerCompany, String taxRate) {
        String normalizedCategory = normalizeInvoiceCategory(invoiceCategory);
        String normalizedSeller = normalizeSellerCompany(sellerCompany);
        int percent = taxRatePercent(normalizeTaxRate(taxRate)) + feeMarkupPercent(normalizedSeller, normalizedCategory);
        return BigDecimal.valueOf(percent).movePointLeft(2).setScale(4, RoundingMode.HALF_UP);
    }

    /**
     * 扣除金额 = 开票金额 × 扣除费率（余额以人民币计，充值 1:1 到账），四舍五入到分；
     * 极小金额四舍五入为 0 时按最低 ¥0.01 扣除（扣费流水要求金额大于 0）
     */
    public BigDecimal calculateDeductAmount(BigDecimal amount, String invoiceCategory, String sellerCompany, String taxRate) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal deduct = amount.multiply(calculateFeeRate(invoiceCategory, sellerCompany, taxRate)).setScale(2, RoundingMode.HALF_UP);
        return deduct.compareTo(MIN_DEDUCT_AMOUNT) < 0 ? MIN_DEDUCT_AMOUNT : deduct;
    }

    /**
     * 扣费说明，用于额度流水备注，例如「普通公司普票，税率 6% + 3% = 扣除费率 9%」
     */
    public static String describeFee(String sellerCompany, String invoiceCategory, String taxRate) {
        int markup = feeMarkupPercent(sellerCompany, invoiceCategory);
        int taxPercent = taxRatePercent(taxRate);
        String taxLabel = taxPercent == 0 ? "免税" : "税率 " + taxPercent + "%";
        return ("TECH".equals(sellerCompany) ? "科技公司" : "普通公司")
                + ("VAT_SPECIAL".equals(invoiceCategory) ? "专票" : "普票")
                + "，" + taxLabel + " + " + markup + "% = 扣除费率 " + (taxPercent + markup) + "%";
    }

    /**
     * 发票应退还金额：优先使用开票时记录的实际扣除金额；缺失时按开票时记录的扣除费率还原
     */
    private BigDecimal resolveRefundAmount(Invoice invoice) {
        if (invoice.getDeductedQuota() != null && invoice.getDeductedQuota().compareTo(BigDecimal.ZERO) > 0) {
            return invoice.getDeductedQuota();
        }
        if (invoice.getAmount() == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal feeRate = invoice.getFeeRate() != null
                ? invoice.getFeeRate()
                : calculateFeeRate(invoice.getInvoiceCategory(), invoice.getSellerCompany(), invoice.getTaxRate());
        return invoice.getAmount().multiply(feeRate).setScale(2, RoundingMode.HALF_UP);
    }

    private String normalizeSubmissionType(String submissionType) {
        return switch (submissionType == null ? "" : submissionType.trim().toUpperCase(Locale.ROOT)) {
            case "API" -> "API";
            case "MANUAL" -> "MANUAL";
            default -> throw new IllegalArgumentException("不支持的发票提交方式");
        };
    }

    /**
     * 标准化金额：设置为两位小数
     */
    private BigDecimal normalizeAmount(BigDecimal amount) {
        return amount == null ? null : amount.setScale(2, RoundingMode.UNNECESSARY);
    }

    private void validateSingleInvoice(String companyName, String taxNumber, BigDecimal amount,
                                       String invoiceType) {
        validateSingleInvoice(companyName, taxNumber, amount, invoiceType, "NORMAL");
    }

    private void validateSingleInvoice(String companyName, String taxNumber, BigDecimal amount,
                                       String invoiceType, String invoiceCategory) {
        validateSingleInvoice(companyName, taxNumber, amount, invoiceType, invoiceCategory, "DEFAULT");
    }

    private void validateSingleInvoice(String companyName, String taxNumber, BigDecimal amount,
                                       String invoiceType, String invoiceCategory, String sellerCompany) {
        String validationMessage = validateCompanyName(companyName);
        if (validationMessage == null) {
            validationMessage = validateTaxNumber(taxNumber);
        }
        if (validationMessage == null) {
            validationMessage = validateAmount(amount);
        }
        if (validationMessage == null) {
            validationMessage = validateInvoiceType(invoiceType);
        }
        if (validationMessage == null) {
            validationMessage = validateInvoiceCategory(invoiceCategory);
        }
        if (validationMessage == null) {
            validationMessage = validateSellerCompany(sellerCompany);
        }
        if (validationMessage != null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, validationMessage);
        }
    }

    @Transactional
    public BatchInvoiceResponse createInvoicesBatch(Long userId, String idempotencyKey,
                                                     List<BatchInvoiceItemRequest> items) {
        return createInvoicesBatch(userId, "USER", idempotencyKey, items, "MANUAL", false);
    }

    @Transactional
    public BatchInvoiceResponse createInvoicesBatch(Long userId, String idempotencyKey,
                                                     List<BatchInvoiceItemRequest> items,
                                                     String submissionType) {
        return createInvoicesBatch(userId, "USER", idempotencyKey, items, submissionType, false);
    }

    @Transactional
    public BatchInvoiceResponse createInvoicesBatch(Long userId, String idempotencyKey,
                                                     List<BatchInvoiceItemRequest> items,
                                                     String submissionType,
                                                     boolean duplicateInvoiceRequest) {
        return createInvoicesBatch(userId, "USER", idempotencyKey, items, submissionType, duplicateInvoiceRequest);
    }

    @Transactional
    public BatchInvoiceResponse createInvoicesBatch(Long operatorUserId, String operatorRole,
                                                     String idempotencyKey,
                                                     List<BatchInvoiceItemRequest> items,
                                                     String submissionType) {
        return createInvoicesBatch(operatorUserId, operatorRole, idempotencyKey, items, submissionType, false);
    }

    @Transactional
    public BatchInvoiceResponse createInvoicesBatch(Long operatorUserId, String operatorRole,
                                                     String idempotencyKey,
                                                     List<BatchInvoiceItemRequest> items,
                                                     String submissionType,
                                                     boolean duplicateInvoiceRequest) {
        Long effectiveUserId = resolveEffectiveUserId(operatorUserId, operatorRole);
        boolean isAdmin = "ADMIN".equals(operatorRole);

        String normalizedSubmissionType = normalizeSubmissionType(submissionType);
        List<NormalizedBatchItem> normalizedItems = validateAndNormalizeBatch(items, duplicateInvoiceRequest);
        String requestHash = computeRequestHash(normalizedItems);

        InvoiceBatch existingBatch = findBatchByIdempotencyKey(effectiveUserId, idempotencyKey);
        if (existingBatch != null) {
            return handleExistingBatch(existingBatch, requestHash);
        }

        BigDecimal totalAmount = normalizedItems.stream()
                .map(NormalizedBatchItem::amount)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);

        InvoiceBatch batch = new InvoiceBatch();
        batch.setUserId(effectiveUserId);
        batch.setIdempotencyKey(idempotencyKey);
        batch.setRequestHash(requestHash);
        batch.setTotalCount(normalizedItems.size());
        batch.setTotalAmount(totalAmount);
        batch.setStatus("COMPLETED");

        try {
            invoiceBatchMapper.insert(batch);
        } catch (DuplicateKeyException exception) {
            InvoiceBatch concurrentlyCreated = invoiceBatchMapper.selectByIdempotencyKeyForUpdate(
                    effectiveUserId, idempotencyKey);
            if (concurrentlyCreated == null) {
                throw exception;
            }
            return handleExistingBatch(concurrentlyCreated, requestHash);
        }

        List<Invoice> invoices = normalizedItems.stream().map(item -> {
            Invoice invoice = new Invoice();
            invoice.setCompanyName(item.companyName());
            invoice.setTaxNumber(item.taxNumber());
            invoice.setSpecification(item.specification());
            invoice.setUnit(item.unit());
            invoice.setQuantity(item.quantity());
            invoice.setUnitPrice(item.unitPrice());
            invoice.setAmount(item.amount());
            invoice.setInvoiceType(item.invoiceType());
            invoice.setInvoiceCategory(item.invoiceCategory());
            invoice.setSellerCompany(item.sellerCompany());
            invoice.setTaxRate(item.taxRate());
            invoice.setFeeRate(item.feeRate());
            invoice.setDeductedQuota(item.deductAmount());
            invoice.setRemark(item.remark());
            invoice.setStatus("PENDING");
            invoice.setIsProcessed(false);
            invoice.setSubmissionType(normalizedSubmissionType);
            invoice.setUserId(effectiveUserId);
            invoice.setBatchId(batch.getId());
            invoice.setBatchRowNumber(item.rowNumber());
            invoice.setIdempotencyKey(null);
            return invoice;
        }).toList();

        List<Invoice> createdInvoices;
        try {
            if (invoiceMapper.insertBatch(invoices) != invoices.size()) {
                throw new IllegalStateException("批量写入数量不一致");
            }
            // 批量插入成功后扣除对应额度并关联批次ID（按各自主体和票种计算扣除额度）
            BigDecimal totalDeductAmount = normalizedItems.stream()
                    .map(NormalizedBatchItem::deductAmount)
                    .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
            UserQuotaTransaction batchTx;
            if (isAdmin) {
                batchTx = userQuotaService.deductBatchQuota(effectiveUserId, totalDeductAmount, batch.getId(),
                        operatorUserId, "ADMIN");
            } else {
                batchTx = userQuotaService.deductBatchQuota(effectiveUserId, totalDeductAmount, batch.getId());
            }
            createdInvoices = invoiceMapper.selectByBatchId(batch.getId());
            String batchOperatorType = isAdmin ? "ADMIN" : ("API".equals(normalizedSubmissionType) ? "API" : "USER");
            String batchSource = isAdmin ? "管理员代批量提交" : ("API".equals(normalizedSubmissionType) ? "OpenAPI 批量提交" : "批量提交");
            recordBatchSubmission(createdInvoices, batch, batchOperatorType, operatorUserId, batchSource,
                    batchTx, totalDeductAmount);
        } catch (BusinessException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, 50000,
                    "批量创建失败，已回滚所有记录");
        }

        return buildBatchResponse(batch, createdInvoices);
    }

    private InvoiceBatch findBatchByIdempotencyKey(Long userId, String idempotencyKey) {
        LambdaQueryWrapper<InvoiceBatch> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(InvoiceBatch::getUserId, userId)
                .eq(InvoiceBatch::getIdempotencyKey, idempotencyKey);
        return invoiceBatchMapper.selectOne(wrapper);
    }

    private List<NormalizedBatchItem> validateAndNormalizeBatch(List<BatchInvoiceItemRequest> items) {
        return validateAndNormalizeBatch(items, false);
    }

    private List<NormalizedBatchItem> validateAndNormalizeBatch(List<BatchInvoiceItemRequest> items, boolean duplicateInvoiceRequest) {
        if (items == null || items.isEmpty() || items.size() > maxBatchItems) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40001,
                    "单次批量申请数量为 1～" + maxBatchItems + " 条");
        }

        List<BatchInvoiceRowError> errors = new ArrayList<>();
        List<NormalizedBatchItem> normalizedItems = new ArrayList<>(items.size());
        Set<Integer> rowNumbers = new HashSet<>();
        Set<String> rowFingerprints = new HashSet<>();

        for (int index = 0; index < items.size(); index++) {
            BatchInvoiceItemRequest item = items.get(index);
            int rowNumber = item != null && item.getRowNumber() != null
                    ? item.getRowNumber() : index + 1;
            int initialErrorCount = errors.size();

            if (rowNumber < 1) {
                addBatchError(errors, rowNumber, "rowNumber", "原始行号必须大于等于 1");
            }
            if (!rowNumbers.add(rowNumber)) {
                addBatchError(errors, rowNumber, "rowNumber", "原始行号在批次内重复");
            }

            String companyName = normalizeCompanyName(
                    item == null ? null : item.getCompanyName());
            String companyNameError = validateCompanyName(companyName);
            if (companyNameError != null) {
                addBatchError(errors, rowNumber, "companyName", companyNameError);
            }

            String taxNumber = normalizeTaxNumber(
                    item == null ? null : item.getTaxNumber());
            String taxNumberError = validateTaxNumber(taxNumber);
            if (taxNumberError != null) {
                addBatchError(errors, rowNumber, "taxNumber", taxNumberError);
            }

            String specification = normalizeOptionalText(
                    item == null ? null : item.getSpecification());
            String specificationError = validateSpecification(specification);
            if (specificationError != null) {
                addBatchError(errors, rowNumber, "specification", specificationError);
            }

            String unit = normalizeOptionalText(
                    item == null ? null : item.getUnit());
            String unitError = validateUnit(unit);
            if (unitError != null) {
                addBatchError(errors, rowNumber, "unit", unitError);
            }

            String quantityValue = item == null || item.getQuantity() == null
                    ? "" : item.getQuantity().trim();
            Integer quantity = null;
            String quantityError = null;
            if (!quantityValue.isEmpty()) {
                if (!quantityValue.matches("^[1-9]\\d*$")) {
                    quantityError = "数量必须为大于等于 1 的整数";
                } else {
                    try {
                        quantity = Integer.valueOf(quantityValue);
                    } catch (NumberFormatException ex) {
                        quantityError = "数量超出有效整数范围";
                    }
                }
            }
            if (quantityError != null) {
                addBatchError(errors, rowNumber, "quantity", quantityError);
            }

            String unitPriceValue = item == null || item.getUnitPrice() == null
                    ? "" : item.getUnitPrice().trim();
            BigDecimal unitPrice = null;
            BigDecimal normalizedUnitPrice = null;
            String unitPriceError = null;
            if (!unitPriceValue.isEmpty()) {
                if (!DECIMAL_AMOUNT_PATTERN.matcher(unitPriceValue).matches()) {
                    unitPriceError = "单价格式不正确，应为最多 10 位整数和 2 位小数";
                } else {
                    unitPrice = new BigDecimal(unitPriceValue);
                    unitPriceError = validateUnitPrice(unitPrice);
                }
            }
            if (unitPriceError != null) {
                addBatchError(errors, rowNumber, "unitPrice", unitPriceError);
            } else {
                normalizedUnitPrice = normalizeUnitPrice(unitPrice);
            }

            if (quantityError == null && unitPriceError == null && (quantity == null) != (normalizedUnitPrice == null)) {
                if (quantity == null) {
                    addBatchError(errors, rowNumber, "quantity", "填写单价时数量不能为空");
                } else {
                    addBatchError(errors, rowNumber, "unitPrice", "填写数量时单价不能为空");
                }
            }

            String amountValue = item == null || item.getAmount() == null
                    ? "" : item.getAmount().trim();
            BigDecimal amount = null;
            BigDecimal normalizedAmount = null;
            String amountError;
            if (amountValue.isEmpty()) {
                amountError = "开票金额不能为空";
            } else if (!DECIMAL_AMOUNT_PATTERN.matcher(amountValue).matches()) {
                amountError = "开票金额格式不正确，应为最多 10 位整数和 2 位小数";
            } else {
                amount = new BigDecimal(amountValue);
                amountError = validateAmount(amount);
            }
            if (amountError != null) {
                addBatchError(errors, rowNumber, "amount", amountError);
            } else {
                normalizedAmount = normalizeAmount(amount);
                if (quantityError == null && unitPriceError == null && quantity != null && normalizedUnitPrice != null) {
                    String pairError = validatePricingPairAndAmount(quantity, normalizedUnitPrice, normalizedAmount);
                    if (pairError != null) {
                        addBatchError(errors, rowNumber, "amount", pairError);
                    }
                }
            }

            String invoiceType = normalizeInvoiceType(
                    item == null ? null : item.getInvoiceType());
            String invoiceTypeError = validateInvoiceType(invoiceType);
            if (invoiceTypeError != null) {
                addBatchError(errors, rowNumber, "invoiceType", invoiceTypeError);
            }

            String invoiceCategory = normalizeInvoiceCategory(
                    item == null ? null : item.getInvoiceCategory());
            String invoiceCategoryError = validateInvoiceCategory(invoiceCategory);
            if (invoiceCategoryError != null) {
                addBatchError(errors, rowNumber, "invoiceCategory", invoiceCategoryError);
            }

            String sellerCompany = normalizeSellerCompany(
                    item == null ? null : item.getSellerCompany());
            String sellerCompanyError = validateSellerCompany(sellerCompany);
            if (sellerCompanyError != null) {
                addBatchError(errors, rowNumber, "sellerCompany", sellerCompanyError);
            }

            String taxRate = normalizeTaxRate(
                    item == null ? null : item.getTaxRate());
            String taxRateError = sellerCompanyError == null && invoiceCategoryError == null
                    ? validateTaxRate(taxRate, sellerCompany, invoiceCategory)
                    : validateTaxRate(taxRate);
            if (taxRateError != null) {
                addBatchError(errors, rowNumber, "taxRate", taxRateError);
            }

            String remark = item == null || item.getRemark() == null
                    ? null : item.getRemark().trim();

            if (errors.size() == initialErrorCount) {
                if (!duplicateInvoiceRequest) {
                    String fingerprint = companyName + '\u0000' + (taxNumber == null ? "" : taxNumber) + '\u0000'
                            + (specification == null ? "" : specification) + '\u0000' + (unit == null ? "" : unit) + '\u0000'
                            + (quantity == null ? "" : quantity) + '\u0000'
                            + (normalizedUnitPrice == null ? "" : normalizedUnitPrice.toPlainString()) + '\u0000'
                            + normalizedAmount.toPlainString() + '\u0000' + invoiceType + '\u0000' + invoiceCategory + '\u0000' + sellerCompany
                            + '\u0000' + taxRate;
                    if (!rowFingerprints.add(fingerprint)) {
                        addBatchError(errors, rowNumber, "row", "该行与批次内其他行完全重复");
                    }
                }
                BigDecimal feeRate = calculateFeeRate(invoiceCategory, sellerCompany, taxRate);
                BigDecimal deductAmount = calculateDeductAmount(normalizedAmount, invoiceCategory, sellerCompany, taxRate);
                normalizedItems.add(new NormalizedBatchItem(
                        rowNumber, companyName, taxNumber, specification, unit, quantity, normalizedUnitPrice,
                        normalizedAmount, invoiceType, invoiceCategory, sellerCompany, taxRate, feeRate, deductAmount, remark));
            }
        }

        if (!errors.isEmpty()) {
            throw new BatchValidationException(errors);
        }
        return List.copyOf(normalizedItems);
    }

    /**
     * 校验开票类型，返回错误信息或 null
     */
    private String validateInvoiceType(String invoiceType) {
        if (invoiceType == null || invoiceType.isEmpty()) {
            return "开票类型不能为空";
        }
        if (!ALLOWED_INVOICE_TYPES.contains(invoiceType)) {
            return "开票类型必须为技术服务费、AI订阅服务费、计算服务费、研发和技术服务、信息系统服务、AI算力、网络技术服务或资料打印服务费";
        }
        if (invoiceType.length() > 100) {
            return "开票类型不能超过 100 个字符";
        }
        return null;
    }

    /**
     * 校验发票票种，返回错误信息或 null
     */
    private String validateInvoiceCategory(String invoiceCategory) {
        if (invoiceCategory == null || invoiceCategory.isEmpty()) {
            return "发票票种不能为空";
        }
        if (!ALLOWED_INVOICE_CATEGORIES.contains(invoiceCategory)) {
            return "发票票种必须为 NORMAL（普票）或 VAT_SPECIAL（专票）";
        }
        return null;
    }

    /**
     * 校验公司名称，返回错误信息或 null
     */
    private String validateCompanyName(String companyName) {
        if (companyName == null || companyName.isEmpty()) {
            return "公司名称不能为空";
        }
        if (companyName.length() > 200) {
            return "公司名称不能超过 200 个字符";
        }
        return null;
    }

    /**
     * 校验税号，返回错误信息或 null（选填，最长 100 字符）
     */
    private String validateTaxNumber(String taxNumber) {
        if (taxNumber == null || taxNumber.isEmpty()) {
            return null;
        }
        if (taxNumber.length() > 100) {
            return "税号不能超过 100 个字符";
        }
        return null;
    }

    /**
     * 校验金额，返回错误信息或 null
     */
    private String validateAmount(BigDecimal amount) {
        if (amount == null) {
            return "开票金额不能为空";
        }
        if (amount.compareTo(MIN_INVOICE_AMOUNT) < 0) {
            return "开票金额必须大于等于 0.01";
        }
        if (amount.scale() > 2) {
            return "开票金额最多 2 位小数";
        }
        if (Math.max(0, amount.precision() - amount.scale()) > 10) {
            return "开票金额最多 10 位整数";
        }
        return null;
    }

    private void addBatchError(List<BatchInvoiceRowError> errors, int rowNumber,
                               String field, String message) {
        errors.add(new BatchInvoiceRowError(rowNumber, field, 42202, message));
    }

    private String computeRequestHash(List<NormalizedBatchItem> items) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (NormalizedBatchItem item : items) {
                updateDigest(digest, Integer.toString(item.rowNumber()));
                updateDigest(digest, item.companyName());
                updateDigest(digest, item.taxNumber());
                // 仅在填写了规格型号/单位时参与哈希，保证未填写的历史批次幂等重放哈希保持不变
                if (item.specification() != null || item.unit() != null) {
                    updateDigest(digest, item.specification());
                    updateDigest(digest, item.unit());
                }
                // 仅在填写了数量/单价时参与哈希，保证未填写的历史批次幂等重放哈希保持不变
                if (item.quantity() != null || item.unitPrice() != null) {
                    updateDigest(digest, item.quantity() == null ? null : Integer.toString(item.quantity()));
                    updateDigest(digest, item.unitPrice() == null ? null : item.unitPrice().toPlainString());
                }
                updateDigest(digest, item.amount().toPlainString());
                updateDigest(digest, item.invoiceType());
                updateDigest(digest, item.invoiceCategory());
                updateDigest(digest, item.sellerCompany());
                // 仅在非免税时参与哈希，保证新增税率字段前的历史批次幂等重放哈希保持不变
                if (!DEFAULT_TAX_RATE.equals(item.taxRate())) {
                    updateDigest(digest, item.taxRate());
                }
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 算法不可用", exception);
        }
    }

    private void updateDigest(MessageDigest digest, String value) {
        byte[] bytes = (value == null ? "" : value).getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    private BatchInvoiceResponse handleExistingBatch(InvoiceBatch existingBatch,
                                                      String currentHash) {
        if (!existingBatch.getRequestHash().equals(currentHash)) {
            throw new BusinessException(HttpStatus.CONFLICT, 40902,
                    "该幂等键已用于不同的批次内容");
        }

        return buildBatchResponse(
                existingBatch, invoiceMapper.selectByBatchId(existingBatch.getId()));
    }

    private BatchInvoiceResponse buildBatchResponse(InvoiceBatch batch, List<Invoice> invoices) {
        if (invoices.size() != batch.getTotalCount()) {
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, 50000,
                    "批次结果不完整，请联系管理员");
        }
        List<BatchInvoiceItemResult> results = invoices.stream()
                .map(invoice -> new BatchInvoiceItemResult(
                        invoice.getBatchRowNumber(),
                        invoice.getId(),
                        "SUCCESS",
                        "申请成功"
                ))
                .toList();

        BatchInvoiceResponse response = new BatchInvoiceResponse();
        response.setBatchId(batch.getId());
        response.setTotal(batch.getTotalCount());
        response.setSuccessCount(results.size());
        response.setFailureCount(0);
        response.setTotalAmount(batch.getTotalAmount().setScale(2).toPlainString());
        response.setItems(results);
        return response;
    }

    private record NormalizedBatchItem(
            int rowNumber,
            String companyName,
            String taxNumber,
            String specification,
            String unit,
            Integer quantity,
            BigDecimal unitPrice,
            BigDecimal amount,
            String invoiceType,
            String invoiceCategory,
            String sellerCompany,
            String taxRate,
            BigDecimal feeRate,
            BigDecimal deductAmount,
            String remark
    ) {
    }

    public List<InvoiceResponse> getInvoicesByUserId(Long userId) {
        User user = userMapper.selectById(userId);
        String username = user != null ? user.getUsername() : null;
        LambdaQueryWrapper<Invoice> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Invoice::getUserId, userId).orderByDesc(Invoice::getCreatedAt);
        return invoiceMapper.selectList(wrapper).stream()
                .map(invoice -> InvoiceResponse.from(invoice, uploadRoot, username)).toList();
    }

    public List<InvoiceResponse> getAllInvoices() {
        LambdaQueryWrapper<Invoice> wrapper = new LambdaQueryWrapper<>();
        wrapper.orderByDesc(Invoice::getCreatedAt);
        List<Invoice> invoices = invoiceMapper.selectList(wrapper);
        if (invoices.isEmpty()) {
            return List.of();
        }
        Set<Long> userIds = invoices.stream().map(Invoice::getUserId).collect(Collectors.toSet());
        Map<Long, String> userMap = userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, User::getUsername));
        return invoices.stream()
                .map(invoice -> InvoiceResponse.from(invoice, uploadRoot, userMap.get(invoice.getUserId())))
                .toList();
    }

    /**
     * 管理员修改发票申请信息（公司名称、税号、开票金额、开票类型、备注）。
     * 已开票（COMPLETED）的发票不允许修改金额，以避免与已归档的发票文件不一致。
     */
    @Transactional
    public InvoiceResponse adminUpdateInvoice(Long invoiceId, String companyName, String taxNumber,
                                              BigDecimal amount, String invoiceType, String remark) {
        return adminUpdateInvoice(invoiceId, companyName, taxNumber, amount, invoiceType, "NORMAL", remark, null);
    }

    @Transactional
    public InvoiceResponse adminUpdateInvoice(Long invoiceId, String companyName, String taxNumber,
                                              BigDecimal amount, String invoiceType, String remark,
                                              Long operatorId) {
        return adminUpdateInvoice(invoiceId, companyName, taxNumber, amount, invoiceType, "NORMAL", remark, operatorId);
    }

    @Transactional
    public InvoiceResponse adminUpdateInvoice(Long invoiceId, String companyName, String taxNumber,
                                              BigDecimal amount, String invoiceType, String invoiceCategory, String remark,
                                              Long operatorId) {
        return adminUpdateInvoice(invoiceId, companyName, taxNumber, amount, invoiceType, invoiceCategory, null, remark, operatorId);
    }

    @Transactional
    public InvoiceResponse adminUpdateInvoice(Long invoiceId, String companyName, String taxNumber,
                                              BigDecimal amount, String invoiceType, String invoiceCategory,
                                              String sellerCompany, String remark, Long operatorId) {
        return adminUpdateInvoice(invoiceId, companyName, taxNumber, amount, invoiceType, invoiceCategory,
                sellerCompany, remark, operatorId, null, null);
    }

    /**
     * 管理员修改发票申请信息。specification / unit 为 null 表示保持原值，空白字符串表示清空。
     */
    @Transactional
    public InvoiceResponse adminUpdateInvoice(Long invoiceId, String companyName, String taxNumber,
                                              BigDecimal amount, String invoiceType, String invoiceCategory,
                                              String sellerCompany, String remark, Long operatorId,
                                              String specification, String unit) {
        return adminUpdateInvoice(invoiceId, companyName, taxNumber, amount, invoiceType, invoiceCategory,
                sellerCompany, remark, operatorId, specification, unit, null);
    }

    /**
     * 管理员修改发票申请信息。specification / unit / taxRate 为 null 表示保持原值；
     * specification / unit 传空白字符串表示清空。
     */
    @Transactional
    public InvoiceResponse adminUpdateInvoice(Long invoiceId, String companyName, String taxNumber,
                                              BigDecimal amount, String invoiceType, String invoiceCategory,
                                              String sellerCompany, String remark, Long operatorId,
                                              String specification, String unit, String taxRate) {
        return adminUpdateInvoice(invoiceId, companyName, taxNumber, amount, invoiceType, invoiceCategory,
                sellerCompany, remark, operatorId, specification, unit, taxRate, null, null, null);
    }

    /**
     * 管理员修改发票申请信息。specification / unit / taxRate / quantity / unitPrice 为 null 表示保持原值；
     * specification / unit 传空白字符串表示清空；clearQuantityAndUnitPrice 为 true 时清空数量与单价。
     */
    @Transactional
    public InvoiceResponse adminUpdateInvoice(Long invoiceId, String companyName, String taxNumber,
                                              BigDecimal amount, String invoiceType, String invoiceCategory,
                                              String sellerCompany, String remark, Long operatorId,
                                              String specification, String unit, String taxRate,
                                              Integer quantity, BigDecimal unitPrice, Boolean clearQuantityAndUnitPrice) {
        String normalizedCompanyName = normalizeCompanyName(companyName);
        String normalizedTaxNumber = normalizeTaxNumber(taxNumber);
        String normalizedInvoiceType = normalizeInvoiceType(invoiceType);
        String normalizedInvoiceCategory = normalizeInvoiceCategory(invoiceCategory);

        Invoice invoice = requireInvoice(invoiceId);

        String existingCategory = invoice.getInvoiceCategory() != null ? invoice.getInvoiceCategory() : "NORMAL";
        String existingSeller = invoice.getSellerCompany() != null ? invoice.getSellerCompany() : "DEFAULT";
        String normalizedSellerCompany = sellerCompany != null ? normalizeSellerCompany(sellerCompany) : existingSeller;
        String normalizedSpecification = specification != null
                ? normalizeOptionalText(specification) : invoice.getSpecification();
        String normalizedUnit = unit != null ? normalizeOptionalText(unit) : invoice.getUnit();
        boolean clearPricingPair = Boolean.TRUE.equals(clearQuantityAndUnitPrice);
        Integer resolvedQuantity = clearPricingPair ? null : (quantity != null ? quantity : invoice.getQuantity());
        BigDecimal resolvedUnitPrice = clearPricingPair ? null : (unitPrice != null ? unitPrice : invoice.getUnitPrice());
        String existingTaxRate = invoice.getTaxRate() != null ? invoice.getTaxRate() : DEFAULT_TAX_RATE;
        // 未传税率时保持原值；原税率在新的「主体 + 票种」下不可选时：普票回落为免税，专票保留原值由校验提示必须选择税率
        String normalizedTaxRate = taxRate != null
                ? normalizeTaxRate(taxRate)
                : (!"VAT_SPECIAL".equals(normalizedInvoiceCategory)
                        && !allowedTaxRates(normalizedSellerCompany, normalizedInvoiceCategory).contains(existingTaxRate)
                        ? DEFAULT_TAX_RATE : existingTaxRate);
        validateSingleInvoice(normalizedCompanyName, normalizedTaxNumber, amount, normalizedInvoiceType, normalizedInvoiceCategory, normalizedSellerCompany);
        validateSpecificationAndUnit(normalizedSpecification, normalizedUnit);
        validatePricingPairAndAmountOrThrow(resolvedQuantity, resolvedUnitPrice, amount);
        BigDecimal normalizedUnitPrice = normalizeUnitPrice(resolvedUnitPrice);
        validateTaxRateOrThrow(normalizedTaxRate, normalizedSellerCompany, normalizedInvoiceCategory);
        BigDecimal normalizedAmount = normalizeAmount(amount);

        // 已取消的发票不允许修改
        if ("CANCELLED".equals(invoice.getStatus())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, 42201,
                    "已取消的发票不能修改");
        }

        // 待红冲或已红冲的发票不允许修改
        String redFlushStatus = invoice.getRedFlushStatus() != null ? invoice.getRedFlushStatus() : "NONE";
        if ("PENDING".equals(redFlushStatus) || "COMPLETED".equals(redFlushStatus)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, 42201,
                    "待红冲或已红冲的发票不能修改发票信息");
        }

        // 扣费只在影响计费的字段（金额 / 出票主体 / 票种 / 税率）变化时按新规则重算并补扣或退还差额；
        // 仅修改抬头、备注等信息时保留开票时的扣除费率与扣除金额，避免历史发票被按新费率重新计费
        BigDecimal oldDeductAmount = resolveRefundAmount(invoice);
        BigDecimal oldFeeRate = invoice.getFeeRate() != null
                ? invoice.getFeeRate()
                : calculateFeeRate(existingCategory, existingSeller, existingTaxRate);
        boolean billingChanged = invoice.getAmount() == null
                || invoice.getAmount().compareTo(normalizedAmount) != 0
                || !Objects.equals(existingCategory, normalizedInvoiceCategory)
                || !Objects.equals(existingSeller, normalizedSellerCompany)
                || !Objects.equals(existingTaxRate, normalizedTaxRate);
        BigDecimal newDeductAmount = billingChanged
                ? calculateDeductAmount(normalizedAmount, normalizedInvoiceCategory, normalizedSellerCompany, normalizedTaxRate)
                : oldDeductAmount;
        BigDecimal newFeeRate = billingChanged
                ? calculateFeeRate(normalizedInvoiceCategory, normalizedSellerCompany, normalizedTaxRate)
                : oldFeeRate;
        List<String> changes = describeAdminChanges(invoice, normalizedCompanyName, normalizedTaxNumber,
                normalizedAmount, normalizedInvoiceType, existingCategory, normalizedInvoiceCategory,
                existingSeller, normalizedSellerCompany, existingTaxRate, normalizedTaxRate,
                normalizedSpecification, normalizedUnit, resolvedQuantity, normalizedUnitPrice,
                remark == null ? null : remark.trim());
        UserQuotaTransaction adjustTx = null;
        BigDecimal quotaDiff = BigDecimal.ZERO;
        if (oldDeductAmount.compareTo(newDeductAmount) != 0) {
            log.info("[Admin] Invoice #{} deduct amount changed: {} -> {} (userId={})",
                    invoiceId, oldDeductAmount.toPlainString(),
                    newDeductAmount.toPlainString(), invoice.getUserId());

            BigDecimal diff = newDeductAmount.subtract(oldDeductAmount);
            quotaDiff = diff;
            adjustTx = userQuotaService.adjustQuotaForInvoiceAmountChange(
                    invoice.getUserId(), diff, invoiceId, operatorId);
        }

        LambdaUpdateWrapper<Invoice> update = new LambdaUpdateWrapper<>();
        update.eq(Invoice::getId, invoiceId)
                .set(Invoice::getCompanyName, normalizedCompanyName)
                .set(Invoice::getTaxNumber, normalizedTaxNumber)
                .set(Invoice::getSpecification, normalizedSpecification)
                .set(Invoice::getUnit, normalizedUnit)
                .set(Invoice::getQuantity, resolvedQuantity)
                .set(Invoice::getUnitPrice, normalizedUnitPrice)
                .set(Invoice::getAmount, normalizedAmount)
                .set(Invoice::getInvoiceType, normalizedInvoiceType)
                .set(Invoice::getInvoiceCategory, normalizedInvoiceCategory)
                .set(Invoice::getSellerCompany, normalizedSellerCompany)
                .set(Invoice::getTaxRate, normalizedTaxRate)
                .set(Invoice::getFeeRate, newFeeRate)
                .set(Invoice::getDeductedQuota, newDeductAmount)
                .set(Invoice::getRemark, remark == null ? null : remark.trim())
                .set(Invoice::getUpdatedAt, LocalDateTime.now());

        invoiceMapper.update(null, update);

        Invoice updated = requireInvoice(invoiceId);
        if (!changes.isEmpty() || quotaDiff.signum() != 0) {
            String quotaNote = quotaDiff.signum() > 0
                    ? "补扣 ¥" + quotaDiff.toPlainString()
                    : (quotaDiff.signum() < 0 ? "退还 ¥" + quotaDiff.abs().toPlainString() : null);
            List<String> parts = new ArrayList<>(changes);
            if (quotaNote != null) {
                parts.add(quotaNote);
            }
            recordEvent(updated, InvoiceEvent.ADMIN_UPDATED, "ADMIN", operatorId,
                    quotaDiff.signum() != 0 ? quotaDiff.negate() : null, adjustTx, String.join("；", parts));
        }
        User user = userMapper.selectById(updated.getUserId());
        String username = user != null ? user.getUsername() : null;
        log.info("[Admin] Invoice #{} updated successfully (userId={})", invoiceId, invoice.getUserId());
        return InvoiceResponse.from(updated, uploadRoot, username);
    }

    /**
     * 更新发票的用户已处理标记（用户仅可更新自己的发票，管理员或开票员可更新任意发票）
     */
    @Transactional
    public InvoiceResponse updateInvoiceProcessed(Long invoiceId, Long currentUserId,
                                                  boolean isAdminOrClerk, boolean isProcessed) {
        Invoice invoice = requireInvoice(invoiceId);
        if (!isAdminOrClerk && !Objects.equals(invoice.getUserId(), currentUserId)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, 40301, "无权修改其他用户的发票处理状态");
        }
        if (!"COMPLETED".equals(invoice.getStatus())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, 42201, "只有已开票的发票可以标记处理状态");
        }

        LambdaUpdateWrapper<Invoice> update = new LambdaUpdateWrapper<>();
        update.eq(Invoice::getId, invoiceId)
                .set(Invoice::getIsProcessed, isProcessed)
                .set(Invoice::getUpdatedAt, LocalDateTime.now());
        invoiceMapper.update(null, update);

        Invoice updated = requireInvoice(invoiceId);
        User user = userMapper.selectById(updated.getUserId());
        String username = user != null ? user.getUsername() : null;
        return InvoiceResponse.from(updated, uploadRoot, username);
    }

    /**
     * 批量更新发票的用户已处理标记（仅允许更新属于自己的已开票发票，管理员或开票员可批量更新任意已开票发票）
     */
    @Transactional
    public int batchUpdateInvoiceProcessed(List<Long> invoiceIds, Long currentUserId,
                                           boolean isAdminOrClerk, boolean isProcessed) {
        if (invoiceIds == null || invoiceIds.isEmpty()) {
            return 0;
        }
        List<Long> cleanIds = invoiceIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (cleanIds.isEmpty()) {
            return 0;
        }
        LambdaUpdateWrapper<Invoice> update = new LambdaUpdateWrapper<>();
        update.in(Invoice::getId, cleanIds)
                .eq(Invoice::getStatus, "COMPLETED")
                .set(Invoice::getIsProcessed, isProcessed)
                .set(Invoice::getUpdatedAt, LocalDateTime.now());
        if (!isAdminOrClerk) {
            update.eq(Invoice::getUserId, currentUserId);
        }
        return invoiceMapper.update(null, update);
    }

    /**
     * 用户或管理员取消未开票的发票申请（仅允许取消状态为 PENDING 的发票）
     * 取消后会退还相应的额度给发票所属用户
     */
    @Transactional
    public InvoiceResponse cancelInvoice(Long invoiceId, Long userId, boolean isAdmin) {
        return cancelInvoice(invoiceId, userId, isAdmin, "USER");
    }

    /**
     * @param channel 非管理员取消时的操作来源：USER（网页）或 API（OpenAPI），用于发票流转记录
     */
    @Transactional
    public InvoiceResponse cancelInvoice(Long invoiceId, Long userId, boolean isAdmin, String channel) {
        Invoice invoice = requireInvoice(invoiceId);
        
        // 验证权限：非管理员只能取消自己的发票
        if (!isAdmin && !Objects.equals(invoice.getUserId(), userId)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, 40301, "无权取消其他用户的发票");
        }
        
        // 验证状态：只能取消待开票的发票
        if (!"PENDING".equals(invoice.getStatus())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, 42201, "只能取消待开票的发票申请");
        }
        
        // 使用乐观锁更新状态，防止并发问题
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<Invoice> update = new LambdaUpdateWrapper<>();
        update.eq(Invoice::getId, invoiceId)
                .eq(Invoice::getStatus, "PENDING")
                .set(Invoice::getStatus, "CANCELLED")
                .set(Invoice::getUpdatedAt, now);
        
        int updated = invoiceMapper.update(null, update);
        if (updated != 1) {
            throw new BusinessException(HttpStatus.CONFLICT, 40902, "该发票已被处理，无法取消");
        }
        
        // 退还额度给发票所属用户（精准原样退还当时实际扣除额度）
        BigDecimal cancelRefundAmount = resolveRefundAmount(invoice);
        UserQuotaTransaction cancelTx = userQuotaService.refundQuota(invoice.getUserId(), cancelRefundAmount, invoiceId, "取消发票申请");
        recordEvent(invoice, InvoiceEvent.CANCELLED, isAdmin ? "ADMIN" : channel, userId,
                cancelRefundAmount, cancelTx, isAdmin ? "管理员取消申请，退还额度" : "取消申请，退还额度");
        
        log.info("[Invoice] Invoice #{} cancelled by user {} (owner={}, amount={})",
                invoiceId, userId, invoice.getUserId(), invoice.getAmount());
        
        Invoice cancelled = requireInvoice(invoiceId);
        User user = userMapper.selectById(cancelled.getUserId());
        String username = user != null ? user.getUsername() : null;
        return InvoiceResponse.from(cancelled, uploadRoot, username);
    }

    @Transactional
    public InvoiceResponse cancelInvoice(Long invoiceId, Long userId) {
        return cancelInvoice(invoiceId, userId, false);
    }

    /**
     * 用户申请发票红冲
     */
    @Transactional
    public InvoiceResponse applyRedFlush(Long invoiceId, Long userId, String reason) {
        if (!StringUtils.hasText(reason)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40001, "红冲申请原因不能为空");
        }
        String trimmedReason = reason.trim();
        if (trimmedReason.length() > 500) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40001, "红冲原因最多500个字符");
        }

        Invoice invoice = requireInvoice(invoiceId);
        if (!Objects.equals(invoice.getUserId(), userId)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, 40301, "无权申请其他用户的发票红冲");
        }

        if (!"COMPLETED".equals(invoice.getStatus())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, 42201, "只有已开票的发票可以申请红冲");
        }

        String currentRedFlushStatus = invoice.getRedFlushStatus() != null ? invoice.getRedFlushStatus() : "NONE";
        if ("PENDING".equals(currentRedFlushStatus)) {
            throw new BusinessException(HttpStatus.CONFLICT, 40902, "该发票已有待处理的红冲申请，请勿重复提交");
        }
        if ("COMPLETED".equals(currentRedFlushStatus)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, 42201, "该发票已经完成红冲，无法再次申请");
        }

        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<Invoice> update = new LambdaUpdateWrapper<>();
        update.eq(Invoice::getId, invoiceId)
                .eq(Invoice::getStatus, "COMPLETED")
                .and(w -> {
                    if ("NONE".equals(currentRedFlushStatus)) {
                        w.eq(Invoice::getRedFlushStatus, "NONE").or().isNull(Invoice::getRedFlushStatus);
                    } else {
                        w.eq(Invoice::getRedFlushStatus, currentRedFlushStatus);
                    }
                })
                .set(Invoice::getRedFlushStatus, "PENDING")
                .set(Invoice::getRedFlushReason, trimmedReason)
                .set(Invoice::getRedFlushRemark, null)
                .set(Invoice::getRedFlushApplyTime, now)
                .set(Invoice::getUpdatedAt, now);

        int updated = invoiceMapper.update(null, update);
        if (updated != 1) {
            throw new BusinessException(HttpStatus.CONFLICT, 40902, "发票状态已变更，请刷新后重试");
        }

        log.info("[Invoice] Invoice #{} applied red flush by user {} (reason: {})", invoiceId, userId, trimmedReason);
        recordEvent(invoice, InvoiceEvent.RED_FLUSH_APPLIED, "USER", userId, null, null,
                ("REJECTED".equals(currentRedFlushStatus) ? "再次申请红冲，原因：" : "申请红冲，原因：") + trimmedReason);

        Invoice updatedInvoice = requireInvoice(invoiceId);
        User user = userMapper.selectById(updatedInvoice.getUserId());
        String username = user != null ? user.getUsername() : null;
        return InvoiceResponse.from(updatedInvoice, uploadRoot, username);
    }

    /**
     * 管理员或开票员确认红冲标记（支持处理用户申请或主动冲红），并退还用户额度
     */
    @Transactional
    public InvoiceResponse confirmRedFlush(Long invoiceId, Long operatorId, String remark) {
        Invoice invoice = requireInvoice(invoiceId);

        if (!"COMPLETED".equals(invoice.getStatus())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, 42201, "只有已开票的发票可以进行红冲标记");
        }
        String currentRedFlushStatus = invoice.getRedFlushStatus() != null ? invoice.getRedFlushStatus() : "NONE";
        if ("COMPLETED".equals(currentRedFlushStatus)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, 42201, "该发票已经完成红冲，请勿重复操作");
        }

        String trimmedRemark = remark != null ? remark.trim() : null;
        if (trimmedRemark != null && trimmedRemark.length() > 500) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40001, "红冲备注最多500个字符");
        }

        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<Invoice> update = new LambdaUpdateWrapper<>();
        update.eq(Invoice::getId, invoiceId)
                .eq(Invoice::getStatus, "COMPLETED")
                .and(w -> {
                    if ("NONE".equals(currentRedFlushStatus)) {
                        w.eq(Invoice::getRedFlushStatus, "NONE").or().isNull(Invoice::getRedFlushStatus);
                    } else {
                        w.eq(Invoice::getRedFlushStatus, currentRedFlushStatus);
                    }
                })
                .set(Invoice::getRedFlushStatus, "COMPLETED")
                .set(Invoice::getRedFlushRemark, trimmedRemark)
                .set(Invoice::getRedFlushCompleteTime, now)
                .set(Invoice::getRedFlushOperatorId, operatorId)
                .set(Invoice::getUpdatedAt, now);

        // 若之前未由用户发起申请（即主动冲红），自动补充申请原因与申请时间
        if (!StringUtils.hasText(invoice.getRedFlushReason())) {
            String defaultReason = StringUtils.hasText(trimmedRemark) ? trimmedRemark : "开票员/管理员主动作废冲红";
            update.set(Invoice::getRedFlushReason, defaultReason)
                    .set(Invoice::getRedFlushApplyTime, now);
        }

        int updated = invoiceMapper.update(null, update);
        if (updated != 1) {
            throw new BusinessException(HttpStatus.CONFLICT, 40902, "发票状态已变更，请刷新后重试");
        }

        // 退还额度给发票所属用户（带操作人审计信息，精准原样退还当时实际扣除额度）
        BigDecimal flushRefundAmount = resolveRefundAmount(invoice);
        String refundRemark = "发票红冲退还额度" + (StringUtils.hasText(trimmedRemark) ? " (" + trimmedRemark + ")" : "");
        UserQuotaTransaction flushTx = userQuotaService.refundQuota(invoice.getUserId(), flushRefundAmount, invoiceId, refundRemark, operatorId, "ADMIN");
        String confirmDetail = ("PENDING".equals(currentRedFlushStatus) ? "确认红冲申请" : "管理员主动红冲")
                + "，退还额度" + (StringUtils.hasText(trimmedRemark) ? "，备注：" + trimmedRemark : "");
        recordEvent(invoice, InvoiceEvent.RED_FLUSH_CONFIRMED, "ADMIN", operatorId, flushRefundAmount, flushTx, confirmDetail);

        log.info("[Invoice] Invoice #{} red flush confirmed by operator {} (owner={}, amount={})",
                invoiceId, operatorId, invoice.getUserId(), invoice.getAmount());

        Invoice updatedInvoice = requireInvoice(invoiceId);
        User user = userMapper.selectById(updatedInvoice.getUserId());
        String username = user != null ? user.getUsername() : null;
        return InvoiceResponse.from(updatedInvoice, uploadRoot, username);
    }

    /**
     * 管理员或开票员驳回红冲申请
     */
    @Transactional
    public InvoiceResponse rejectRedFlush(Long invoiceId, Long operatorId, String reason) {
        if (!StringUtils.hasText(reason)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40001, "驳回原因不能为空");
        }
        String trimmedReason = reason.trim();
        if (trimmedReason.length() > 500) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40001, "驳回原因最多500个字符");
        }

        Invoice invoice = requireInvoice(invoiceId);
        if (!"COMPLETED".equals(invoice.getStatus())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, 42201, "只有已开票的发票可以进行驳回操作");
        }
        if (!"PENDING".equals(invoice.getRedFlushStatus())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, 42201, "该发票无待处理的红冲申请");
        }

        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<Invoice> update = new LambdaUpdateWrapper<>();
        update.eq(Invoice::getId, invoiceId)
                .eq(Invoice::getStatus, "COMPLETED")
                .eq(Invoice::getRedFlushStatus, "PENDING")
                .set(Invoice::getRedFlushStatus, "REJECTED")
                .set(Invoice::getRedFlushRemark, trimmedReason)
                .set(Invoice::getRedFlushCompleteTime, now)
                .set(Invoice::getRedFlushOperatorId, operatorId)
                .set(Invoice::getUpdatedAt, now);

        int updated = invoiceMapper.update(null, update);
        if (updated != 1) {
            throw new BusinessException(HttpStatus.CONFLICT, 40902, "发票状态已变更，请刷新后重试");
        }

        log.info("[Invoice] Invoice #{} red flush rejected by operator {} (reason: {})",
                invoiceId, operatorId, trimmedReason);
        recordEvent(invoice, InvoiceEvent.RED_FLUSH_REJECTED, "ADMIN", operatorId, null, null, "驳回红冲，原因：" + trimmedReason);

        Invoice updatedInvoice = requireInvoice(invoiceId);
        User user = userMapper.selectById(updatedInvoice.getUserId());
        String username = user != null ? user.getUsername() : null;
        return InvoiceResponse.from(updatedInvoice, uploadRoot, username);
    }

    /**
     * 获取待处理的红冲申请总数
     */
    public long getPendingRedFlushCount() {
        return invoiceMapper.selectCount(
                new LambdaQueryWrapper<Invoice>()
                        .eq(Invoice::getStatus, "COMPLETED")
                        .eq(Invoice::getRedFlushStatus, "PENDING")
        );
    }

    public com.invoice.dto.DashboardStats getDashboardStats() {
        // 1. 全局统计指标（总数、待开数、已开数、已完成总金额、待开总金额）
        InvoiceMapper.OverallStat overallStat = invoiceMapper.selectOverallStat();

        // 2. 查询各用户统计
        List<InvoiceMapper.UserInvoiceStat> userStats = invoiceMapper.selectUserInvoiceStats();

        // 3. 批量一次性查询所有用户的时间线数据（已限制最近 90 天，仅 COMPLETED 状态）
        Map<Long, List<InvoiceMapper.TimelineStatWithUser>> timelineByUser =
                invoiceMapper.selectAllTimelineStats().stream()
                        .collect(Collectors.groupingBy(InvoiceMapper.TimelineStatWithUser::userId));

        List<com.invoice.dto.DashboardStats.UserInvoiceStats> userInvoiceStats = (userStats == null ? List.<InvoiceMapper.UserInvoiceStat>of() : userStats).stream()
                .map(stat -> {
                    List<com.invoice.dto.DashboardStats.TimelineData> timeline =
                            timelineByUser.getOrDefault(stat.userId(), List.of()).stream()
                                    .map(ts -> new com.invoice.dto.DashboardStats.TimelineData(
                                            ts.date(),
                                            ts.count(),
                                            ts.amount()
                                    ))
                                    .toList();
                    return new com.invoice.dto.DashboardStats.UserInvoiceStats(
                            stat.userId(),
                            stat.username(),
                            stat.completedCount(),
                            stat.pendingCount(),
                            stat.totalAmount(),
                            timeline
                    );
                })
                .toList();

        // 4. 开票类目统计
        List<InvoiceMapper.InvoiceTypeStat> dbTypeStats = invoiceMapper.selectInvoiceTypeStats();
        List<com.invoice.dto.DashboardStats.InvoiceTypeStat> typeStats = (dbTypeStats == null ? List.<InvoiceMapper.InvoiceTypeStat>of() : dbTypeStats).stream()
                .map(t -> new com.invoice.dto.DashboardStats.InvoiceTypeStat(
                        t.invoiceType(),
                        t.count(),
                        t.amount()
                ))
                .toList();

        // 5. 企业抬头开票排行 TOP 10
        List<InvoiceMapper.CompanyStat> dbCompanyStats = invoiceMapper.selectTopCompanyStats();
        List<com.invoice.dto.DashboardStats.CompanyStat> companyTopStats = (dbCompanyStats == null ? List.<InvoiceMapper.CompanyStat>of() : dbCompanyStats).stream()
                .map(c -> new com.invoice.dto.DashboardStats.CompanyStat(
                        c.companyName(),
                        c.count(),
                        c.amount()
                ))
                .toList();

        // 6. 24小时时段分布
        List<InvoiceMapper.HourStat> dbHourStats = invoiceMapper.selectHourDistributionStats();
        Map<Integer, Long> hourMap = (dbHourStats == null ? List.<InvoiceMapper.HourStat>of() : dbHourStats).stream()
                .filter(h -> h.hour() != null)
                .collect(Collectors.toMap(InvoiceMapper.HourStat::hour, InvoiceMapper.HourStat::count, (a, b) -> a));
        List<com.invoice.dto.DashboardStats.HourStat> hourDistribution = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            hourDistribution.add(new com.invoice.dto.DashboardStats.HourStat(h, hourMap.getOrDefault(h, 0L)));
        }

        // 7. 每日综合走势（近90天）
        List<InvoiceMapper.DailyTrendStat> dbDailyTrend = invoiceMapper.selectDailyTrendStats();
        List<com.invoice.dto.DashboardStats.DailyTrendStat> dailyTrend = (dbDailyTrend == null ? List.<InvoiceMapper.DailyTrendStat>of() : dbDailyTrend).stream()
                .map(d -> new com.invoice.dto.DashboardStats.DailyTrendStat(
                        d.date(),
                        d.completedCount(),
                        d.completedAmount(),
                        d.createdCount(),
                        d.pendingCount(),
                        d.cancelledCount()
                ))
                .toList();

        // 8. 金额区间分布统计（使用数据库单条 SQL 聚合，消除全量实体拉取至 JVM 内存的开销）
        InvoiceMapper.AmountRangeSummary rangeSummary = invoiceMapper.selectAmountRangeSummary();
        List<com.invoice.dto.DashboardStats.AmountRangeStat> amountRangeStats = buildAmountRangeStats(rangeSummary);

        // 9. 额度与资金池统计
        UserQuotaMapper.QuotaPoolSummary quotaSummary = userQuotaMapper != null ? userQuotaMapper.selectQuotaPoolSummary() : null;
        Long pendingRechargeCount = rechargeRequestMapper != null ? rechargeRequestMapper.countPendingRequests() : 0L;
        com.invoice.dto.DashboardStats.QuotaPoolStat quotaPoolStats = new com.invoice.dto.DashboardStats.QuotaPoolStat(
                quotaSummary != null && quotaSummary.totalBalance() != null ? quotaSummary.totalBalance() : BigDecimal.ZERO,
                quotaSummary != null && quotaSummary.totalRecharged() != null ? quotaSummary.totalRecharged() : BigDecimal.ZERO,
                quotaSummary != null && quotaSummary.totalDeducted() != null ? quotaSummary.totalDeducted() : BigDecimal.ZERO,
                pendingRechargeCount != null ? pendingRechargeCount : 0L
        );

        // 10. 供应商结算统计
        BigDecimal totalSettledAmount = BigDecimal.ZERO;
        if (supplierSettlementService != null) {
            BigDecimal settled = supplierSettlementService.getTotalSettledAmount();
            if (settled != null) {
                totalSettledAmount = settled;
            }
        }
        BigDecimal totalAmount = overallStat != null && overallStat.totalAmount() != null ? overallStat.totalAmount() : BigDecimal.ZERO;
        // 未结款项 = 累计已开金额 - 累计已结算金额。支持负数（提前给供应商结款时为负，后续开票自动抵扣）
        BigDecimal unsettledAmount = totalAmount.subtract(totalSettledAmount);

        // 11. 渠道提交统计
        List<InvoiceMapper.ChannelStat> dbChannelStats = invoiceMapper.selectChannelStats();
        List<com.invoice.dto.DashboardStats.ChannelStat> channelStats = (dbChannelStats == null ? List.<InvoiceMapper.ChannelStat>of() : dbChannelStats).stream()
                .map(c -> new com.invoice.dto.DashboardStats.ChannelStat(
                        c.channel(),
                        c.count(),
                        c.amount()
                ))
                .toList();

        // 12. 票种统计（增值税普票 vs 专票）
        List<InvoiceMapper.CategoryStat> dbCategoryStats = invoiceMapper.selectInvoiceCategoryStats();
        List<com.invoice.dto.DashboardStats.CategoryStat> categoryStats = (dbCategoryStats == null ? List.<InvoiceMapper.CategoryStat>of() : dbCategoryStats).stream()
                .map(c -> new com.invoice.dto.DashboardStats.CategoryStat(
                        c.category(),
                        c.count(),
                        c.amount()
                ))
                .toList();

        // 13. 发票红冲与异常审计统计
        InvoiceMapper.RedFlushSummary dbRedFlush = invoiceMapper.selectRedFlushSummary();
        long redFlushedCount = dbRedFlush != null && dbRedFlush.redFlushedCount() != null ? dbRedFlush.redFlushedCount() : 0L;
        BigDecimal redFlushedAmount = dbRedFlush != null && dbRedFlush.redFlushedAmount() != null ? dbRedFlush.redFlushedAmount() : BigDecimal.ZERO;
        long pendingRedFlush = dbRedFlush != null && dbRedFlush.pendingRedFlushCount() != null ? dbRedFlush.pendingRedFlushCount() : 0L;
        long completedInvoicesCount = overallStat != null && overallStat.completedInvoices() != null ? overallStat.completedInvoices() : 0L;
        double redFlushRate = (completedInvoicesCount + redFlushedCount) > 0
                ? Math.round((redFlushedCount * 100.0 / (completedInvoicesCount + redFlushedCount)) * 10.0) / 10.0
                : 0.0;
        com.invoice.dto.DashboardStats.RedFlushStat redFlushStats = new com.invoice.dto.DashboardStats.RedFlushStat(
                redFlushedCount, redFlushedAmount, pendingRedFlush, redFlushRate
        );

        // 14. 开票履约服务时效统计 (SLA)
        InvoiceMapper.FulfillmentSummary dbFulfillment = invoiceMapper.selectFulfillmentSummary();
        long u30 = dbFulfillment != null && dbFulfillment.under30Min() != null ? dbFulfillment.under30Min() : 0L;
        long u2h = dbFulfillment != null && dbFulfillment.under2Hour() != null ? dbFulfillment.under2Hour() : 0L;
        long u6h = dbFulfillment != null && dbFulfillment.under6Hour() != null ? dbFulfillment.under6Hour() : 0L;
        long u24h = dbFulfillment != null && dbFulfillment.under24Hour() != null ? dbFulfillment.under24Hour() : 0L;
        long o24h = dbFulfillment != null && dbFulfillment.over24Hour() != null ? dbFulfillment.over24Hour() : 0L;
        double avgMins = dbFulfillment != null && dbFulfillment.avgMinutes() != null ? Math.round(dbFulfillment.avgMinutes() * 10.0) / 10.0 : 0.0;
        long totalFulfilled = u30 + u2h + u6h + u24h + o24h;
        double fastRate = totalFulfilled > 0 ? Math.round(((u30 + u2h) * 100.0 / totalFulfilled) * 10.0) / 10.0 : 0.0;
        com.invoice.dto.DashboardStats.FulfillmentStat fulfillmentStats = new com.invoice.dto.DashboardStats.FulfillmentStat(
                u30, u2h, u6h, u24h, o24h, avgMins, fastRate
        );

        // 15. 资金与额度流动统计
        List<com.invoice.dto.DashboardStats.DailyFundFlow> dailyFlows = new ArrayList<>();
        if (userQuotaTransactionMapper != null) {
            List<UserQuotaTransactionMapper.DailyQuotaFlowStat> dbFlows = userQuotaTransactionMapper.selectDailyQuotaFlowStats();
            if (dbFlows != null) {
                dailyFlows = dbFlows.stream()
                        .map(f -> new com.invoice.dto.DashboardStats.DailyFundFlow(
                                f.date(),
                                f.rechargeAmount(),
                                f.deductAmount(),
                                f.rechargeAmount().subtract(f.deductAmount())
                        ))
                        .toList();
            }
        }
        RechargeRequestMapper.RechargeAuditSummary dbAudit = rechargeRequestMapper != null ? rechargeRequestMapper.selectRechargeAuditSummary() : null;
        long appCount = dbAudit != null && dbAudit.approvedCount() != null ? dbAudit.approvedCount() : 0L;
        long rejCount = dbAudit != null && dbAudit.rejectedCount() != null ? dbAudit.rejectedCount() : 0L;
        long pendCount = dbAudit != null && dbAudit.pendingCount() != null ? dbAudit.pendingCount() : 0L;
        BigDecimal appAmount = dbAudit != null && dbAudit.approvedAmount() != null ? dbAudit.approvedAmount() : BigDecimal.ZERO;
        double approvalRate = (appCount + rejCount) > 0 ? Math.round((appCount * 100.0 / (appCount + rejCount)) * 10.0) / 10.0 : 0.0;
        com.invoice.dto.DashboardStats.FundFlowStat fundFlowStats = new com.invoice.dto.DashboardStats.FundFlowStat(
                dailyFlows, appCount, rejCount, pendCount, appAmount, approvalRate
        );

        // 16. 供应商主体公司与票种开票细分统计（普通/科技 x 普票/专票四大已开额度，含各通道已结 / 未结）
        InvoiceMapper.SellerCategorySummary dbSellerCategory = invoiceMapper.selectSellerCategorySummary();
        List<com.invoice.dto.DashboardStats.SellerCategoryStat> sellerCategoryStats = buildSellerCategoryStats(dbSellerCategory, totalAmount);

        // 17. 供应商开票与结算月度对账走势（按通道独立累计余额，月末余额与通道卡片一致）
        List<com.invoice.dto.DashboardStats.SettlementTrendStat> settlementTrends = buildSettlementTrends(sellerCategoryStats);

        // 18. 开票税率分布 / 盖章业务统计 / 扣费收入汇总
        List<com.invoice.dto.DashboardStats.TaxRateStat> taxRateStats = buildTaxRateStats(invoiceMapper.selectTaxRateBreakdown());
        com.invoice.dto.DashboardStats.SealServiceStat sealServiceStats = buildSealServiceStats(
                sealDocumentMapper != null ? sealDocumentMapper.selectSealServiceSummary() : null);
        com.invoice.dto.DashboardStats.FeeIncomeStat feeIncomeStats = buildFeeIncomeStats(sellerCategoryStats, sealServiceStats);

        return new com.invoice.dto.DashboardStats(
                overallStat != null && overallStat.totalInvoices() != null ? overallStat.totalInvoices() : 0L,
                overallStat != null && overallStat.pendingInvoices() != null ? overallStat.pendingInvoices() : 0L,
                overallStat != null && overallStat.completedInvoices() != null ? overallStat.completedInvoices() : 0L,
                totalAmount,
                overallStat != null && overallStat.pendingAmount() != null ? overallStat.pendingAmount() : BigDecimal.ZERO,
                totalSettledAmount,
                unsettledAmount,
                userInvoiceStats,
                typeStats,
                companyTopStats,
                amountRangeStats,
                hourDistribution,
                dailyTrend,
                quotaPoolStats,
                channelStats,
                categoryStats,
                redFlushStats,
                fulfillmentStats,
                fundFlowStats,
                settlementTrends,
                sellerCategoryStats,
                taxRateStats,
                sealServiceStats,
                feeIncomeStats
        );
    }

    /** 税率排序：免税在前，其余按数值升序 */
    private static int taxRateSortKey(String taxRate) {
        try {
            return taxRatePercent(taxRate);
        } catch (IllegalArgumentException exception) {
            return Integer.MAX_VALUE;
        }
    }

    private List<com.invoice.dto.DashboardStats.TaxRateStat> buildTaxRateStats(List<InvoiceMapper.TaxRateBreakdownRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        return rows.stream()
                .filter(Objects::nonNull)
                .map(row -> {
                    BigDecimal amount = row.amount() != null ? row.amount() : BigDecimal.ZERO;
                    BigDecimal deducted = row.deductedAmount() != null ? row.deductedAmount() : BigDecimal.ZERO;
                    BigDecimal rate = amount.signum() > 0 ? deducted.divide(amount, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO;
                    return new com.invoice.dto.DashboardStats.TaxRateStat(
                            row.sellerCompany(), row.invoiceCategory(), row.taxRate(),
                            row.count() != null ? row.count() : 0L, amount, deducted, rate);
                })
                .sorted(java.util.Comparator
                        .comparing(com.invoice.dto.DashboardStats.TaxRateStat::sellerCompany)
                        .thenComparing(com.invoice.dto.DashboardStats.TaxRateStat::invoiceCategory)
                        .thenComparingInt(stat -> taxRateSortKey(stat.taxRate())))
                .toList();
    }

    private com.invoice.dto.DashboardStats.SealServiceStat buildSealServiceStats(
            com.invoice.mapper.SealDocumentMapper.SealServiceSummary summary) {
        if (summary == null) {
            return com.invoice.dto.DashboardStats.SealServiceStat.empty();
        }
        return new com.invoice.dto.DashboardStats.SealServiceStat(
                Objects.requireNonNullElse(summary.totalCount(), 0L),
                Objects.requireNonNullElse(summary.pendingCount(), 0L),
                Objects.requireNonNullElse(summary.completedCount(), 0L),
                Objects.requireNonNullElse(summary.rejectedCount(), 0L),
                Objects.requireNonNullElse(summary.cancelledCount(), 0L),
                Objects.requireNonNullElse(summary.sealAmountTotal(), BigDecimal.ZERO),
                Objects.requireNonNullElse(summary.feeIncome(), BigDecimal.ZERO),
                Objects.requireNonNullElse(summary.minFeeCount(), 0L),
                Objects.requireNonNullElse(summary.rateFeeCount(), 0L),
                Objects.requireNonNullElse(summary.legacyCount(), 0L));
    }

    private com.invoice.dto.DashboardStats.FeeIncomeStat buildFeeIncomeStats(
            List<com.invoice.dto.DashboardStats.SellerCategoryStat> channels,
            com.invoice.dto.DashboardStats.SealServiceStat seal) {
        BigDecimal invoiceIncome = BigDecimal.ZERO;
        BigDecimal invoiceAmount = BigDecimal.ZERO;
        long invoiceCount = 0L;
        for (com.invoice.dto.DashboardStats.SellerCategoryStat channel : channels) {
            invoiceIncome = invoiceIncome.add(Objects.requireNonNullElse(channel.deductedQuota(), BigDecimal.ZERO));
            invoiceAmount = invoiceAmount.add(Objects.requireNonNullElse(channel.completedAmount(), BigDecimal.ZERO));
            invoiceCount += Objects.requireNonNullElse(channel.completedCount(), 0L);
        }
        BigDecimal effectiveRate = invoiceAmount.signum() > 0
                ? invoiceIncome.divide(invoiceAmount, 4, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        BigDecimal sealIncome = seal != null ? Objects.requireNonNullElse(seal.feeIncome(), BigDecimal.ZERO) : BigDecimal.ZERO;
        return new com.invoice.dto.DashboardStats.FeeIncomeStat(
                invoiceIncome, invoiceAmount, invoiceCount, effectiveRate, sealIncome, invoiceIncome.add(sealIncome));
    }

    private List<com.invoice.dto.DashboardStats.SellerCategoryStat> buildSellerCategoryStats(
            InvoiceMapper.SellerCategorySummary summary, BigDecimal totalAmount) {
        // 各通道已结算金额（按出票主体 × 票种分类型结算），通道未结 = 通道已开票面金额 - 通道已结
        Map<String, BigDecimal> settledByChannel = supplierSettlementService != null
                ? supplierSettlementService.getSettledAmountByChannel()
                : Map.of();
        if (settledByChannel == null) {
            settledByChannel = Map.of();
        }
        InvoiceMapper.SellerCategorySummary s = summary != null
                ? summary
                : new InvoiceMapper.SellerCategorySummary(null, null, null, null, null, null, null, null, null, null, null, null);

        return List.of(
                createSellerCategoryStat("default_normal", "普通公司·普票", "DEFAULT", "普通公司", "NORMAL", "普通发票",
                        s.defaultNormalAmount(), s.defaultNormalCount(), s.defaultNormalDeductedQuota(), new BigDecimal("0.0300"), totalAmount, settledByChannel),
                createSellerCategoryStat("default_special", "普通公司·专票", "DEFAULT", "普通公司", "VAT_SPECIAL", "增值税专用发票",
                        s.defaultSpecialAmount(), s.defaultSpecialCount(), s.defaultSpecialDeductedQuota(), new BigDecimal("0.0400"), totalAmount, settledByChannel),
                createSellerCategoryStat("tech_normal", "科技公司·普票", "TECH", "科技公司", "NORMAL", "普通发票",
                        s.techNormalAmount(), s.techNormalCount(), s.techNormalDeductedQuota(), new BigDecimal("0.0400"), totalAmount, settledByChannel),
                createSellerCategoryStat("tech_special", "科技公司·专票", "TECH", "科技公司", "VAT_SPECIAL", "增值税专用发票",
                        s.techSpecialAmount(), s.techSpecialCount(), s.techSpecialDeductedQuota(), new BigDecimal("0.0500"), totalAmount, settledByChannel)
        );
    }

    private com.invoice.dto.DashboardStats.SellerCategoryStat createSellerCategoryStat(
            String key, String label, String sellerCompany, String sellerCompanyName,
            String invoiceCategory, String categoryName, BigDecimal amount, Long count,
            BigDecimal deductedQuota, BigDecimal feeRate, BigDecimal totalAmount,
            Map<String, BigDecimal> settledByChannel) {
        BigDecimal safeAmount = amount != null ? amount : BigDecimal.ZERO;
        Long safeCount = count != null ? count : 0L;
        BigDecimal safeQuota = deductedQuota != null ? deductedQuota : BigDecimal.ZERO;
        // 扣除费率随税率变化（税率 + 加点），通道费率取实际平均值 = 已扣金额 ÷ 已开票面金额；无数据时显示该通道免税/最低档加点
        BigDecimal effectiveFeeRate = safeAmount.compareTo(BigDecimal.ZERO) > 0
                ? safeQuota.divide(safeAmount, 4, RoundingMode.HALF_UP)
                : feeRate;
        double ratio = 0.0;
        if (totalAmount != null && totalAmount.compareTo(BigDecimal.ZERO) > 0) {
            ratio = safeAmount.multiply(BigDecimal.valueOf(100))
                    .divide(totalAmount, 1, RoundingMode.HALF_UP)
                    .doubleValue();
        }
        BigDecimal settled = settledByChannel.getOrDefault(
                SupplierSettlementService.channelKey(sellerCompany, invoiceCategory), BigDecimal.ZERO);
        return new com.invoice.dto.DashboardStats.SellerCategoryStat(
                key, label, sellerCompany, sellerCompanyName, invoiceCategory, categoryName,
                safeAmount, safeCount, safeQuota, effectiveFeeRate, ratio,
                settled, safeAmount.subtract(settled)
        );
    }

    /**
     * 供应商月度对账走势：按结算通道独立累计余额。
     * 通道预结只在本通道内抵扣，因此月末「待付款」= 各通道正数余额之和，「预结待抵扣」= 各通道负数余额绝对值之和，
     * 不能把各通道余额直接相加（否则某通道预结会错误地抵消其他通道的应付）。
     * 以各通道当前余额（与通道卡片一致）为终点，倒推窗口期前的期初余额，再逐月滚动。
     */
    private List<com.invoice.dto.DashboardStats.SettlementTrendStat> buildSettlementTrends(
            List<com.invoice.dto.DashboardStats.SellerCategoryStat> channels) {
        // channelKey(DEFAULT:NORMAL) -> 卡片 key(default_normal)
        Map<String, String> cardKeyByChannel = new HashMap<>();
        Map<String, BigDecimal> balanceByCardKey = new java.util.LinkedHashMap<>();
        for (com.invoice.dto.DashboardStats.SellerCategoryStat ch : channels) {
            cardKeyByChannel.put(SupplierSettlementService.channelKey(ch.sellerCompany(), ch.invoiceCategory()), ch.key());
            balanceByCardKey.put(ch.key(), ch.unsettledAmount() != null ? ch.unsettledAmount() : BigDecimal.ZERO);
        }

        // month -> cardKey -> amount
        Map<String, Map<String, BigDecimal>> invoicedByMonth = groupMonthlyByChannel(
                invoiceMapper.selectRecentMonthlyInvoicedByChannel(), cardKeyByChannel);
        Map<String, Map<String, BigDecimal>> settledByMonth = supplierSettlementMapper != null
                ? groupMonthlyByChannel(supplierSettlementMapper.selectRecentMonthlySettledByChannel(), cardKeyByChannel)
                : new HashMap<>();

        // 汇总所有涉及的月份并排序，至少包含近 6 个月连续月份
        Set<String> allMonths = new TreeSet<>();
        java.time.YearMonth currentMonth = java.time.YearMonth.now();
        for (int i = 5; i >= 0; i--) {
            allMonths.add(currentMonth.minusMonths(i).toString());
        }
        allMonths.addAll(invoicedByMonth.keySet());
        allMonths.addAll(settledByMonth.keySet());

        // 期初余额 = 当前余额 - 窗口期内（开票 - 结算）
        Map<String, BigDecimal> running = new java.util.LinkedHashMap<>(balanceByCardKey);
        for (String month : allMonths) {
            for (String cardKey : running.keySet()) {
                BigDecimal delta = monthlyAmount(invoicedByMonth, month, cardKey)
                        .subtract(monthlyAmount(settledByMonth, month, cardKey));
                running.put(cardKey, running.get(cardKey).subtract(delta));
            }
        }

        List<com.invoice.dto.DashboardStats.SettlementTrendStat> result = new ArrayList<>();
        for (String month : allMonths) {
            BigDecimal monthInvoiced = BigDecimal.ZERO;
            BigDecimal monthSettled = BigDecimal.ZERO;
            BigDecimal payable = BigDecimal.ZERO;
            BigDecimal preSettled = BigDecimal.ZERO;
            Map<String, BigDecimal> settledByChannel = new java.util.LinkedHashMap<>();
            for (String cardKey : running.keySet()) {
                BigDecimal invoiced = monthlyAmount(invoicedByMonth, month, cardKey);
                BigDecimal settled = monthlyAmount(settledByMonth, month, cardKey);
                monthInvoiced = monthInvoiced.add(invoiced);
                monthSettled = monthSettled.add(settled);
                settledByChannel.put(cardKey, settled);
                BigDecimal balance = running.get(cardKey).add(invoiced).subtract(settled);
                running.put(cardKey, balance);
                if (balance.signum() > 0) {
                    payable = payable.add(balance);
                } else {
                    preSettled = preSettled.add(balance.negate());
                }
            }
            result.add(new com.invoice.dto.DashboardStats.SettlementTrendStat(
                    month, monthInvoiced, monthSettled, payable.subtract(preSettled),
                    payable, preSettled, settledByChannel
            ));
        }
        return result;
    }

    private static Map<String, Map<String, BigDecimal>> groupMonthlyByChannel(
            List<InvoiceMapper.MonthlyChannelAmountStat> rows, Map<String, String> cardKeyByChannel) {
        Map<String, Map<String, BigDecimal>> result = new HashMap<>();
        if (rows == null) {
            return result;
        }
        for (InvoiceMapper.MonthlyChannelAmountStat row : rows) {
            if (row == null || row.month() == null || row.sellerCompany() == null || row.invoiceCategory() == null) {
                continue;
            }
            String cardKey = cardKeyByChannel.get(SupplierSettlementService.channelKey(
                    row.sellerCompany().trim().toUpperCase(Locale.ROOT), row.invoiceCategory().trim().toUpperCase(Locale.ROOT)));
            if (cardKey == null) {
                continue;
            }
            BigDecimal amount = row.amount() != null ? row.amount() : BigDecimal.ZERO;
            result.computeIfAbsent(row.month(), k -> new HashMap<>()).merge(cardKey, amount, BigDecimal::add);
        }
        return result;
    }

    private static BigDecimal monthlyAmount(Map<String, Map<String, BigDecimal>> byMonth, String month, String cardKey) {
        Map<String, BigDecimal> m = byMonth.get(month);
        if (m == null) {
            return BigDecimal.ZERO;
        }
        return m.getOrDefault(cardKey, BigDecimal.ZERO);
    }

    private List<com.invoice.dto.DashboardStats.AmountRangeStat> buildAmountRangeStats(InvoiceMapper.AmountRangeSummary summary) {
        long c1 = summary != null && summary.c1() != null ? summary.c1() : 0L;
        BigDecimal a1 = summary != null && summary.a1() != null ? summary.a1() : BigDecimal.ZERO;
        long c2 = summary != null && summary.c2() != null ? summary.c2() : 0L;
        BigDecimal a2 = summary != null && summary.a2() != null ? summary.a2() : BigDecimal.ZERO;
        long c3 = summary != null && summary.c3() != null ? summary.c3() : 0L;
        BigDecimal a3 = summary != null && summary.a3() != null ? summary.a3() : BigDecimal.ZERO;
        long c4 = summary != null && summary.c4() != null ? summary.c4() : 0L;
        BigDecimal a4 = summary != null && summary.a4() != null ? summary.a4() : BigDecimal.ZERO;
        long c5 = summary != null && summary.c5() != null ? summary.c5() : 0L;
        BigDecimal a5 = summary != null && summary.a5() != null ? summary.a5() : BigDecimal.ZERO;

        return List.of(
                new com.invoice.dto.DashboardStats.AmountRangeStat("< 500元", 0L, 500L, c1, a1),
                new com.invoice.dto.DashboardStats.AmountRangeStat("500 - 2,000元", 500L, 2000L, c2, a2),
                new com.invoice.dto.DashboardStats.AmountRangeStat("2,000 - 5,000元", 2000L, 5000L, c3, a3),
                new com.invoice.dto.DashboardStats.AmountRangeStat("5,000 - 10,000元", 5000L, 10000L, c4, a4),
                new com.invoice.dto.DashboardStats.AmountRangeStat("≥ 10,000元", 10000L, null, c5, a5)
        );
    }

    public InvoiceResponse uploadInvoiceFile(Long invoiceId, MultipartFile file) {
        return uploadInvoiceFile(invoiceId, file, null);
    }

    public InvoiceResponse uploadInvoiceFile(Long invoiceId, MultipartFile file, Long operatorId) {
        Invoice invoice = requireInvoice(invoiceId);
        if (!"PENDING".equals(invoice.getStatus()) && !"COMPLETED".equals(invoice.getStatus())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, 42201, "当前发票状态不允许上传发票文件");
        }

        String redFlushStatus = invoice.getRedFlushStatus() != null ? invoice.getRedFlushStatus() : "NONE";
        if ("PENDING".equals(redFlushStatus) || "COMPLETED".equals(redFlushStatus)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, 42201, "待红冲或已红冲的发票不能上传发票文件");
        }

        ValidatedFile validatedFile = validateFile(file);
        String storedFileName = UUID.randomUUID() + "." + validatedFile.storedExtension();
        Path target = resolveStoredFile(storedFileName);
        String oldFilePath = invoice.getFilePath();

        try (InputStream inputStream = file.getInputStream()) {
            Files.copy(inputStream, target);

            LocalDateTime now = LocalDateTime.now();
            LambdaUpdateWrapper<Invoice> update = new LambdaUpdateWrapper<>();
            update.eq(Invoice::getId, invoiceId)
                    .in(Invoice::getStatus, "PENDING", "COMPLETED")
                    .set(Invoice::getFilePath, storedFileName)
                    .set(Invoice::getFileName, validatedFile.originalFileName())
                    .set(Invoice::getStatus, "COMPLETED")
                    .set(Invoice::getUpdatedAt, now);
            if (invoice.getCompletedAt() == null) {
                update.set(Invoice::getCompletedAt, now);
            }

            if (invoiceMapper.update(null, update) != 1) {
                Files.deleteIfExists(target);
                throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, 42201,
                        "该发票已被处理，请刷新后重试");
            }

            boolean firstIssue = "PENDING".equals(invoice.getStatus());
            recordEvent(invoice, firstIssue ? InvoiceEvent.ISSUED : InvoiceEvent.FILE_REPLACED, "ADMIN", operatorId,
                    null, null, (firstIssue ? "上传发票文件，开票完成：" : "替换发票文件：") + validatedFile.originalFileName());

            if (oldFilePath != null && !oldFilePath.isBlank() && !oldFilePath.equals(storedFileName)) {
                try {
                    Path oldTarget = resolveStoredFile(oldFilePath);
                    Files.deleteIfExists(oldTarget);
                } catch (Exception e) {
                    log.warn("[Upload] Failed to delete replaced invoice file: {}", oldFilePath, e);
                }
            }

            User user = userMapper.selectById(invoice.getUserId());
            String username = user != null ? user.getUsername() : null;
            return InvoiceResponse.from(requireInvoice(invoiceId), uploadRoot, username);
        } catch (BusinessException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            deleteFileQuietly(target, exception);
            throw exception;
        } catch (IOException exception) {
            deleteFileQuietly(target, exception);
            throw new IllegalStateException("保存发票文件失败", exception);
        }
    }

    public InvoiceDownload previewInvoiceFile(Long invoiceId, Long currentUserId, boolean admin) {
        return loadInvoiceFile(invoiceId, currentUserId, admin);
    }

    public InvoiceDownload downloadInvoiceFile(Long invoiceId, Long currentUserId, boolean admin) {
        return loadInvoiceFile(invoiceId, currentUserId, admin);
    }

    private InvoiceDownload loadInvoiceFile(Long invoiceId, Long currentUserId, boolean admin) {
        Invoice invoice = requireInvoice(invoiceId);
        if (!admin && !Objects.equals(invoice.getUserId(), currentUserId)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, 40301, "不能下载其他用户的发票");
        }
        if (invoice.getFilePath() == null || invoice.getFileName() == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, 40402, "发票文件不存在");
        }

        Path storedFile = resolveStoredFile(invoice.getFilePath());
        if (!Files.isRegularFile(storedFile)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, 40402, "发票文件不存在");
        }

        AllowedFileType fileType = AllowedFileType.fromExtension(
                StringUtils.getFilenameExtension(invoice.getFileName()));
        if (fileType == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, 40402, "发票文件类型不受支持");
        }

        try {
            return new InvoiceDownload(
                    new FileSystemResource(storedFile),
                    invoice.getFileName(),
                    fileType.mediaType,
                    Files.size(storedFile)
            );
        } catch (IOException exception) {
            throw new IllegalStateException("读取发票文件失败", exception);
        }
    }

    private Invoice requireInvoice(Long invoiceId) {
        Invoice invoice = invoiceMapper.selectById(invoiceId);
        if (invoice == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, 40401, "发票申请不存在");
        }
        return invoice;
    }

    private Invoice findByIdempotencyKey(Long userId, String idempotencyKey) {
        LambdaQueryWrapper<Invoice> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Invoice::getUserId, userId)
                .eq(Invoice::getIdempotencyKey, idempotencyKey);
        return invoiceMapper.selectOne(wrapper);
    }

    private InvoiceResponse validateRepeatedRequest(Invoice existing, String companyName,
                                                    String taxNumber, String specification, String unit,
                                                    Integer quantity, BigDecimal unitPrice,
                                                    BigDecimal amount,
                                                    String invoiceType, String invoiceCategory, String sellerCompany,
                                                    String taxRate) {
        String existingCategory = existing.getInvoiceCategory() != null ? existing.getInvoiceCategory() : "NORMAL";
        String existingSeller = existing.getSellerCompany() != null ? existing.getSellerCompany() : "DEFAULT";
        String existingTaxRate = existing.getTaxRate() != null ? existing.getTaxRate() : DEFAULT_TAX_RATE;
        boolean sameUnitPrice = (existing.getUnitPrice() == null && unitPrice == null)
                || (existing.getUnitPrice() != null && unitPrice != null && existing.getUnitPrice().compareTo(unitPrice) == 0);
        boolean samePayload = Objects.equals(existing.getCompanyName(), companyName)
                && Objects.equals(existing.getTaxNumber(), taxNumber)
                && Objects.equals(existing.getSpecification(), specification)
                && Objects.equals(existing.getUnit(), unit)
                && Objects.equals(existing.getQuantity(), quantity)
                && sameUnitPrice
                && existing.getAmount().compareTo(amount) == 0
                && Objects.equals(existing.getInvoiceType(), invoiceType)
                && Objects.equals(existingCategory, invoiceCategory)
                && Objects.equals(existingSeller, sellerCompany)
                && Objects.equals(existingTaxRate, taxRate);
        if (!samePayload) {
            throw new BusinessException(HttpStatus.CONFLICT, 40902,
                    "Idempotency-Key 已用于其他发票申请");
        }
        return InvoiceResponse.from(existing, uploadRoot);
    }

    private ValidatedFile validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40002, "请选择要上传的发票文件");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BusinessException(HttpStatus.PAYLOAD_TOO_LARGE, 41300, "文件大小不能超过 10MB");
        }

        String originalName = sanitizeOriginalFileName(file.getOriginalFilename());
        AllowedFileType expectedType = AllowedFileType.fromExtension(
                StringUtils.getFilenameExtension(originalName));
        if (expectedType == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, "只支持 JPG、JPEG 和 PNG 图片文件");
        }

        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (!expectedType.acceptsContentType(contentType)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, "文件扩展名与 MIME 类型不匹配");
        }

        try (InputStream inputStream = file.getInputStream()) {
            byte[] header = inputStream.readNBytes(8);
            if (!expectedType.matchesSignature(header)) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, "文件内容与声明的类型不匹配");
            }
        } catch (IOException exception) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, "无法读取上传文件");
        }

        validateDecodedImage(file, expectedType);
        return new ValidatedFile(originalName, expectedType.storedExtension);
    }

    private void validateDecodedImage(MultipartFile file, AllowedFileType expectedType) {
        try (InputStream inputStream = file.getInputStream();
             ImageInputStream imageInput = ImageIO.createImageInputStream(inputStream)) {
            if (imageInput == null) {
                throw invalidImage("图片内容无法解码");
            }

            Iterator<ImageReader> readers = ImageIO.getImageReaders(imageInput);
            if (!readers.hasNext()) {
                throw invalidImage("图片内容无法解码");
            }

            ImageReader reader = readers.next();
            try {
                reader.setInput(imageInput, true, true);
                if (!expectedType.matchesFormat(reader.getFormatName())) {
                    throw invalidImage("图片实际格式与文件扩展名不匹配");
                }

                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                long pixels = (long) width * height;
                if (width <= 0 || height <= 0) {
                    throw invalidImage("图片尺寸不合法");
                }
                if (width > maxImageWidth || height > maxImageHeight || pixels > maxImagePixels) {
                    throw new BusinessException(
                            HttpStatus.PAYLOAD_TOO_LARGE,
                            41301,
                            "图片尺寸过大，最大允许 " + maxImageWidth + "x" + maxImageHeight
                                    + " 且总像素不超过 " + maxImagePixels
                    );
                }

                BufferedImage decoded = reader.read(0);
                if (decoded == null || decoded.getWidth() != width || decoded.getHeight() != height) {
                    throw invalidImage("图片内容不完整或已损坏");
                }
            } finally {
                reader.dispose();
            }
        } catch (BusinessException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw invalidImage("图片内容不完整或已损坏");
        }
    }

    private BusinessException invalidImage(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, 40003, message);
    }

    private String sanitizeOriginalFileName(String originalFilename) {
        if (!StringUtils.hasText(originalFilename)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, "文件名不能为空");
        }
        String cleanName = StringUtils.cleanPath(originalFilename.trim());
        if (cleanName.contains("..") || cleanName.chars().anyMatch(Character::isISOControl)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, "文件名不合法");
        }
        try {
            cleanName = Path.of(cleanName).getFileName().toString();
        } catch (InvalidPathException exception) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, "文件名不合法");
        }
        if (cleanName.length() > 255) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, "文件名不能超过 255 个字符");
        }
        return cleanName;
    }

    private Path resolveStoredFile(String storedFileName) {
        Path resolved = uploadRoot.resolve(storedFileName).normalize();
        if (!resolved.startsWith(uploadRoot)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, 40003, "文件路径不合法");
        }
        return resolved;
    }

    private void deleteFileQuietly(Path file, Throwable originalException) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException cleanupException) {
            originalException.addSuppressed(cleanupException);
        }
    }

    public record InvoiceDownload(Resource resource, String fileName, String contentType, long contentLength) {
    }

    private record ValidatedFile(String originalFileName, String storedExtension) {
    }

    private enum AllowedFileType {
        JPEG("jpg", "image/jpeg", "JPEG", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}),
        PNG("png", "image/png", "PNG", new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});

        private final String storedExtension;
        private final String mediaType;
        private final String imageFormat;
        private final byte[] signature;

        AllowedFileType(String storedExtension, String mediaType, String imageFormat, byte[] signature) {
            this.storedExtension = storedExtension;
            this.mediaType = mediaType;
            this.imageFormat = imageFormat;
            this.signature = signature;
        }

        private static AllowedFileType fromExtension(String extension) {
            if (extension == null) {
                return null;
            }
            return switch (extension.toLowerCase(Locale.ROOT)) {
                case "jpg", "jpeg" -> JPEG;
                case "png" -> PNG;
                default -> null;
            };
        }

        private boolean acceptsContentType(String declaredContentType) {
            return mediaType.equals(declaredContentType)
                    || (this == JPEG && "image/jpg".equals(declaredContentType));
        }

        private boolean matchesFormat(String decodedFormat) {
            return imageFormat.equalsIgnoreCase(decodedFormat)
                    || (this == JPEG && "JPG".equalsIgnoreCase(decodedFormat));
        }

        private boolean matchesSignature(byte[] header) {
            if (header.length < signature.length) {
                return false;
            }
            for (int index = 0; index < signature.length; index++) {
                if (header[index] != signature[index]) {
                    return false;
                }
            }
            return true;
        }
    }

    // ==================== 发票流转事件（税号数据流） ====================

    private void recordEvent(Invoice invoice, String eventType, String operatorType, Long operatorId,
                             BigDecimal quotaDelta, UserQuotaTransaction transaction, String detail) {
        if (invoiceEventService != null) {
            invoiceEventService.record(invoice, eventType, operatorType, operatorId, quotaDelta, transaction, detail);
        }
    }

    private void recordSubmission(Invoice invoice, String operatorType, Long operatorId, String source,
                                  BigDecimal deductAmount, UserQuotaTransaction deductTx) {
        recordEvent(invoice, InvoiceEvent.SUBMITTED, operatorType, operatorId, null, null,
                source + "，开票金额 ¥" + invoice.getAmount().toPlainString());
        recordEvent(invoice, InvoiceEvent.QUOTA_DEDUCTED, operatorType, operatorId, deductAmount.negate(), deductTx,
                deductTx != null && StringUtils.hasText(deductTx.getRemark()) ? deductTx.getRemark() : "开票扣除");
    }

    private void recordBatchSubmission(List<Invoice> invoices, InvoiceBatch batch, String operatorType, Long operatorId,
                                       String source, UserQuotaTransaction batchTx, BigDecimal totalDeductAmount) {
        if (invoiceEventService == null || invoices == null || invoices.isEmpty()) {
            return;
        }
        String txRef = batchTx != null && batchTx.getId() != null ? "（流水 #" + batchTx.getId() + "）" : "";
        List<InvoiceEvent> events = new ArrayList<>(invoices.size() * 2);
        for (Invoice created : invoices) {
            String rowRef = "批次 #" + batch.getId()
                    + (created.getBatchRowNumber() != null ? " 第 " + created.getBatchRowNumber() + " 行" : "");
            events.add(InvoiceEventService.build(created, InvoiceEvent.SUBMITTED, operatorType, operatorId, null,
                    source + "（" + rowRef + "），开票金额 ¥" + created.getAmount().toPlainString()));
            BigDecimal share = created.getDeductedQuota();
            InvoiceEvent deduct = InvoiceEventService.build(created, InvoiceEvent.QUOTA_DEDUCTED, operatorType, operatorId,
                    share != null ? share.negate() : null,
                    "批次 #" + batch.getId() + " 合并扣除 ¥" + totalDeductAmount.toPlainString() + txRef
                            + (share != null ? "，本票占 ¥" + share.toPlainString() : ""));
            if (batchTx != null) {
                deduct.setQuotaTransactionId(batchTx.getId());
            }
            events.add(deduct);
        }
        invoiceEventService.recordAll(events);
    }

    private List<String> describeAdminChanges(Invoice before, String companyName, String taxNumber, BigDecimal amount,
                                              String invoiceType, String oldCategory, String newCategory,
                                              String oldSeller, String newSeller, String oldTaxRate, String newTaxRate,
                                              String specification, String unit, Integer quantity, BigDecimal unitPrice,
                                              String remark) {
        List<String> changes = new ArrayList<>();
        addChange(changes, "公司名称", before.getCompanyName(), companyName);
        addChange(changes, "税号", before.getTaxNumber(), taxNumber);
        if (before.getAmount() == null || amount == null || before.getAmount().compareTo(amount) != 0) {
            addChange(changes, "金额", plain(before.getAmount()), plain(amount));
        }
        addChange(changes, "开票类型", before.getInvoiceType(), invoiceType);
        addChange(changes, "票种", categoryLabel(oldCategory), categoryLabel(newCategory));
        addChange(changes, "开票主体", sellerLabel(oldSeller), sellerLabel(newSeller));
        addChange(changes, "税率", taxRateLabel(oldTaxRate), taxRateLabel(newTaxRate));
        addChange(changes, "规格型号", before.getSpecification(), specification);
        addChange(changes, "单位", before.getUnit(), unit);
        addChange(changes, "数量", before.getQuantity() == null ? null : Integer.toString(before.getQuantity()),
                quantity == null ? null : Integer.toString(quantity));
        addChange(changes, "单价", plain(before.getUnitPrice()), plain(unitPrice));
        String oldRemark = before.getRemark() == null || before.getRemark().isBlank() ? null : before.getRemark().trim();
        String newRemark = remark == null || remark.isBlank() ? null : remark;
        if (!Objects.equals(oldRemark, newRemark)) {
            changes.add("备注已修改");
        }
        return changes;
    }

    private static void addChange(List<String> changes, String label, String oldValue, String newValue) {
        String from = oldValue == null || oldValue.isBlank() ? null : oldValue;
        String to = newValue == null || newValue.isBlank() ? null : newValue;
        if (!Objects.equals(from, to)) {
            changes.add(label + " " + (from == null ? "空" : from) + " → " + (to == null ? "空" : to));
        }
    }

    private static String plain(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String categoryLabel(String category) {
        return "VAT_SPECIAL".equals(category) ? "专票" : "普票";
    }

    private static String sellerLabel(String seller) {
        return "TECH".equals(seller) ? "科技公司" : "普通公司";
    }

    private static String taxRateLabel(String taxRate) {
        return taxRate == null || "EXEMPT".equals(taxRate) ? "免税" : taxRate;
    }
}
