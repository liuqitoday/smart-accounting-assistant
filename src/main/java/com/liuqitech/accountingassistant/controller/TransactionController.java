package com.liuqitech.accountingassistant.controller;

import com.liuqitech.accountingassistant.dto.ApiResponse;
import com.liuqitech.accountingassistant.dto.ImportResult;
import com.liuqitech.accountingassistant.dto.ImageTransactionParseResponse;
import com.liuqitech.accountingassistant.dto.ImportReceipt;
import com.liuqitech.accountingassistant.dto.TransactionCapabilities;
import com.liuqitech.accountingassistant.dto.SaveTransactionRequest;
import com.liuqitech.accountingassistant.dto.TransactionDto;
import com.liuqitech.accountingassistant.dto.TransactionPageDto;
import com.liuqitech.accountingassistant.dto.TransactionParseRequest;
import com.liuqitech.accountingassistant.dto.TransactionParseResponse;
import com.liuqitech.accountingassistant.dto.UndoImportRequest;
import com.liuqitech.accountingassistant.dto.UndoImportResult;
import com.liuqitech.accountingassistant.dto.UpdateTransactionRequest;
import com.liuqitech.accountingassistant.dto.UpdateTagsRequest;
import com.liuqitech.accountingassistant.enums.TransactionType;
import com.liuqitech.accountingassistant.exception.BusinessException;
import com.liuqitech.accountingassistant.exception.ResourceNotFoundException;
import com.liuqitech.accountingassistant.interceptor.LedgerContext;
import com.liuqitech.accountingassistant.service.AiRateLimitService;
import com.liuqitech.accountingassistant.service.ImageTransactionService;
import com.liuqitech.accountingassistant.service.TransactionService;
import com.liuqitech.accountingassistant.service.TransactionSaveService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/**
 * 交易记录控制器（数据归属当前账本，由 X-Ledger-Id 指定）。
 * 错误统一抛异常，由 GlobalExceptionHandler 映射为 HTTP 状态 + ApiResponse 错误体。
 */
@RestController
@RequestMapping("/api/transactions")
public class TransactionController {

    private static final Logger logger = LoggerFactory.getLogger(TransactionController.class);

    private final TransactionService transactionService;
    private final AiRateLimitService aiRateLimitService;
    private final ImageTransactionService imageTransactionService;
    private final TransactionSaveService transactionSaveService;

    public TransactionController(TransactionService transactionService,
                                 AiRateLimitService aiRateLimitService,
                                 ImageTransactionService imageTransactionService,
                                 TransactionSaveService transactionSaveService) {
        this.transactionService = transactionService;
        this.aiRateLimitService = aiRateLimitService;
        this.imageTransactionService = imageTransactionService;
        this.transactionSaveService = transactionSaveService;
    }

    /** 只暴露功能能力与上传限制，不返回模型凭据。 */
    @GetMapping("/capabilities")
    public ApiResponse<TransactionCapabilities> getCapabilities() {
        return ApiResponse.success(imageTransactionService.capabilities());
    }

    /** 截图仅生成待确认草稿，用户通过 /save 逐笔确认后才入账。 */
    @PostMapping(value = "/parse-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ImageTransactionParseResponse> parseImage(
            @RequestParam("file") MultipartFile file, HttpServletRequest request) {
        ImageTransactionService.ValidatedImage image = imageTransactionService.validateImage(file);
        aiRateLimitService.checkAndConsume(LedgerContext.username(request));
        return ApiResponse.success(
                imageTransactionService.parseImage(image, LedgerContext.ledgerId(request)),
                "截图识别完成，请核对后保存");
    }

    /**
     * 解析交易类型字符串
     */
    private TransactionType parseTransactionType(String type) {
        if (type == null || type.isEmpty()) {
            return null;
        }
        try {
            return TransactionType.valueOf(type.toUpperCase());
        } catch (IllegalArgumentException e) {
            // 用 BusinessException 携带友好提示（全局 IAE 处理器出于安全考虑不再回显原始 message）
            throw new BusinessException("无效的交易类型: " + type + "，请使用 INCOME、EXPENSE 或 TRANSFER", "ILLEGAL_ARGUMENT");
        }
    }

    /**
     * 仅解析交易文本（不保存）
     */
    @PostMapping("/parse-only")
    public ApiResponse<TransactionParseResponse> parseTransactionOnly(
            @Valid @RequestBody TransactionParseRequest request,
            HttpServletRequest httpRequest) {

        logger.info("收到交易解析请求（仅解析）: {}", request);

        aiRateLimitService.checkAndConsume(LedgerContext.username(httpRequest));
        Long ledgerId = LedgerContext.ledgerId(httpRequest);
        TransactionParseResponse response = transactionService.parseTransactionOnly(request, ledgerId);
        return ApiResponse.success(response, "交易解析成功");
    }

    /**
     * 保存已解析的交易记录
     */
    @PostMapping("/save")
    public ApiResponse<TransactionParseResponse> saveTransaction(
            @Valid @RequestBody SaveTransactionRequest saveRequest,
            HttpServletRequest request) {

        logger.info("保存交易记录: {}", saveRequest);

        Long ledgerId = LedgerContext.ledgerId(request);
        String username = LedgerContext.username(request);
        TransactionParseResponse response = transactionSaveService.save(saveRequest, ledgerId, username);
        return ApiResponse.success(response, "交易记录保存成功");
    }

    /**
     * 解析交易文本并创建记录
     */
    @PostMapping("/parse")
    public ApiResponse<TransactionParseResponse> parseTransaction(
            @Valid @RequestBody TransactionParseRequest request,
            HttpServletRequest httpRequest) {

        logger.info("收到交易解析请求: {}", request);

        aiRateLimitService.checkAndConsume(LedgerContext.username(httpRequest));
        Long ledgerId = LedgerContext.ledgerId(httpRequest);
        String username = LedgerContext.username(httpRequest);
        TransactionParseResponse response = transactionService.parseAndCreateTransaction(request, ledgerId, username);
        return ApiResponse.success(response, "交易解析成功");
    }

    /**
     * 获取交易记录列表（支持多条件筛选，包括关键词搜索）
     */
    @GetMapping
    public ApiResponse<TransactionPageDto> getTransactions(
            @PageableDefault(size = 20) Pageable pageable,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) List<Long> tagIds,
            @RequestParam(required = false) String createdBy,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Long accountId,
            @RequestParam(required = false) String merchant,
            @RequestParam(required = false) BigDecimal minAmount,
            @RequestParam(required = false) BigDecimal maxAmount,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String cashFlowOnly,
            @RequestParam(required = false) String summaries,
            HttpServletRequest request) {

        Long ledgerId = LedgerContext.ledgerId(request);
        logger.debug("获取账本 {} 的交易记录列表: keyword={}, type={}, status={}, startDate={}, endDate={}, tagIds={}, createdBy={}, categoryId={}, accountId={}, merchant={}, minAmount={}, maxAmount={}",
                ledgerId, keyword, type, status, startDate, endDate, tagIds, createdBy, categoryId, accountId, merchant, minAmount, maxAmount);

        TransactionType transactionType = parseTransactionType(type);
        TransactionPageDto transactions = transactionService.queryTransactions(
                ledgerId, keyword, transactionType, startDate, endDate, tagIds, createdBy, categoryId,
                accountId, merchant, minAmount, maxAmount, pageable,
                status, "1".equals(cashFlowOnly), "1".equals(summaries));

        return ApiResponse.success(transactions);
    }

    /**
     * 根据ID获取交易记录（限定当前账本）
     */
    @GetMapping("/{id}")
    public ApiResponse<TransactionDto> getTransactionById(@PathVariable Long id,
                                                          HttpServletRequest request) {
        Long ledgerId = LedgerContext.ledgerId(request);
        logger.debug("根据ID获取交易记录: {} (ledger={})", id, ledgerId);

        TransactionDto transaction = transactionService.getTransactionById(id, ledgerId)
                .orElseThrow(() -> new ResourceNotFoundException("交易记录不存在: " + id));
        return ApiResponse.success(transaction);
    }

    /**
     * 更新交易记录
     */
    @PutMapping("/{id}")
    public ApiResponse<TransactionDto> updateTransaction(
            @PathVariable Long id,
            @Valid @RequestBody UpdateTransactionRequest updateRequest,
            HttpServletRequest request) {

        Long ledgerId = LedgerContext.ledgerId(request);
        logger.info("账本 {} 更新交易记录: {} -> {}", ledgerId, id, updateRequest);

        TransactionDto updatedTransaction = transactionService.updateTransaction(id, updateRequest, ledgerId)
                .orElseThrow(() -> new ResourceNotFoundException("交易记录不存在: " + id));
        return ApiResponse.success(updatedTransaction, "交易记录更新成功");
    }

    /**
     * 删除交易记录（软删除）
     */
    @DeleteMapping("/{id}")
    public ApiResponse<TransactionDto> deleteTransaction(
            @PathVariable Long id,
            @RequestParam(required = false) Long expectedVersion,
            HttpServletRequest request) {

        Long ledgerId = LedgerContext.ledgerId(request);
        logger.info("账本 {} 删除交易记录: {}（期望版本 {}）", ledgerId, id, expectedVersion);

        TransactionService.MutationResult result = transactionService.deleteTransaction(id, ledgerId, expectedVersion);
        if (!result.changed()) {
            throw new ResourceNotFoundException("交易记录不存在或已删除: " + id);
        }
        return ApiResponse.success(result.transaction(), "交易记录删除成功");
    }

    /**
     * 恢复已删除的交易记录（撤销删除）
     */
    @PostMapping("/{id}/restore")
    public ApiResponse<TransactionDto> restoreTransaction(
            @PathVariable Long id,
            @RequestParam(required = false) Long expectedVersion,
            HttpServletRequest request) {

        Long ledgerId = LedgerContext.ledgerId(request);
        logger.info("账本 {} 恢复交易记录: {}（期望版本 {}）", ledgerId, id, expectedVersion);

        TransactionService.MutationResult result = transactionService.restoreTransaction(id, ledgerId, expectedVersion);
        if (!result.changed()) {
            throw new ResourceNotFoundException("交易记录不存在或未被删除: " + id);
        }
        return ApiResponse.success(result.transaction(), "交易记录恢复成功");
    }

    /**
     * 导出交易记录为CSV（支持筛选条件）。
     * 文件下载需要自定义 Content-Type/Content-Disposition，是唯一保留 ResponseEntity 的场景。
     */
    @GetMapping("/export")
    public ResponseEntity<byte[]> exportTransactions(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) List<Long> tagIds,
            @RequestParam(required = false) String createdBy,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Long accountId,
            @RequestParam(required = false) String merchant,
            @RequestParam(required = false) BigDecimal minAmount,
            @RequestParam(required = false) BigDecimal maxAmount,
            HttpServletRequest request) {

        Long ledgerId = LedgerContext.ledgerId(request);
        logger.info("账本 {} 导出交易记录，筛选条件 - 类型: {}, 日期范围: {} - {}, 标签: {}, 创建人: {}, 分类: {}, 账户: {}, 商家: {}, 金额: {} - {}",
                ledgerId, type, startDate, endDate, tagIds, createdBy, categoryId, accountId, merchant, minAmount, maxAmount);

        TransactionType transactionType = parseTransactionType(type);
        String csv = transactionService.exportTransactionsToCSV(
                ledgerId, transactionType, startDate, endDate, tagIds, createdBy, categoryId,
                accountId, merchant, minAmount, maxAmount);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv; charset=UTF-8"));
        headers.setContentDispositionFormData("attachment", "transactions.csv");

        return ResponseEntity.ok()
                .headers(headers)
                .body(("﻿" + csv).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 更新交易的标签
     */
    @PostMapping("/{id}/tags")
    public ApiResponse<Void> updateTransactionTags(@PathVariable Long id,
                                                   @Valid @RequestBody UpdateTagsRequest req,
                                                   HttpServletRequest request) {
        Long ledgerId = LedgerContext.ledgerId(request);
        logger.info("账本 {} 更新交易 {} 的标签", ledgerId, id);

        transactionService.updateTransactionTags(ledgerId, id, req.getTagIds(), req.getExpectedVersion());
        return ApiResponse.success(null);
    }

    /**
     * 导入交易记录CSV（兼容旧客户端；同样执行查重并支持批次回执）
     */
    @PostMapping("/import")
    public ApiResponse<ImportResult> importTransactions(@RequestParam("file") MultipartFile file,
                                                        @RequestParam(value = "batchId", required = false) String batchId,
                                                        @RequestParam(value = "duplicatePolicy", required = false) String duplicatePolicy,
                                                        HttpServletRequest request) {
        return importCsv(file, batchId, duplicatePolicy, TransactionService.ImportMode.IMPORT, null, request);
    }

    /**
     * 预览 CSV 导入：完整校验并返回计数、疑似重复与错误列表，不写入任何数据
     */
    @PostMapping("/import/preview")
    public ApiResponse<ImportResult> previewImport(@RequestParam("file") MultipartFile file,
                                                   @RequestParam(value = "batchId", required = false) String batchId,
                                                   @RequestParam(value = "duplicatePolicy", required = false) String duplicatePolicy,
                                                   HttpServletRequest request) {
        return importCsv(file, batchId, duplicatePolicy, TransactionService.ImportMode.PREVIEW, null, request);
    }

    /**
     * 确认 CSV 导入：必须携带预览令牌，防止预览后文件或账单变化导致误写
     */
    @PostMapping("/import/confirm")
    public ApiResponse<ImportResult> confirmImport(@RequestParam("file") MultipartFile file,
                                                   @RequestParam(value = "batchId", required = false) String batchId,
                                                   @RequestParam(value = "duplicatePolicy", required = false) String duplicatePolicy,
                                                   @RequestParam(value = "previewToken", required = false) String previewToken,
                                                   HttpServletRequest request) {
        return importCsv(file, batchId, duplicatePolicy, TransactionService.ImportMode.CONFIRM, previewToken, request);
    }

    /**
     * 当前用户在本账本最近 10 次已确认的 CSV 导入回执（供响应丢失后核对与继续撤销）
     */
    @GetMapping("/import/history")
    public ApiResponse<List<ImportReceipt>> importHistory(HttpServletRequest request) {
        Long ledgerId = LedgerContext.ledgerId(request);
        String username = LedgerContext.username(request);
        return ApiResponse.success(transactionService.getImportHistory(ledgerId, username));
    }

    /**
     * 撤销一次批次导入新增的交易（移入最近删除；已更新交易不受影响）
     */
    @PostMapping("/import/undo")
    public ApiResponse<UndoImportResult> undoImport(@RequestBody UndoImportRequest body,
                                                    HttpServletRequest request) {
        Long ledgerId = LedgerContext.ledgerId(request);
        String username = LedgerContext.username(request);
        logger.info("用户 {} 在账本 {} 撤销 CSV 导入", username, ledgerId);
        return ApiResponse.success(transactionService.undoImport(ledgerId, username, body.getUndoId()));
    }

    private ApiResponse<ImportResult> importCsv(MultipartFile file, String batchId, String duplicatePolicy,
                                                TransactionService.ImportMode mode, String previewToken,
                                                HttpServletRequest request) {
        Long ledgerId = LedgerContext.ledgerId(request);
        String username = LedgerContext.username(request);
        logger.info("用户 {} 向账本 {} 上传 CSV 导入（批次 {}，模式 {}）", username, ledgerId, batchId, mode);

        if (file.isEmpty()) {
            throw new BusinessException("文件不能为空");
        }

        String filename = file.getOriginalFilename();
        if (filename == null || !filename.toLowerCase().endsWith(".csv")) {
            throw new BusinessException("只支持 CSV 文件");
        }
        boolean allowDuplicates = duplicatePolicy != null
                && "allow".equalsIgnoreCase(duplicatePolicy.trim());
        ImportResult result = transactionService.importTransactionsFromCSV(
                ledgerId, username, file, batchId, mode, allowDuplicates, previewToken);
        return ApiResponse.success(result);
    }
}
