package com.liuqitech.accountingassistant.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.liuqitech.accountingassistant.dto.ImportReceipt;
import com.liuqitech.accountingassistant.dto.ImportResult;
import com.liuqitech.accountingassistant.dto.PageResponseDto;
import com.liuqitech.accountingassistant.dto.SaveTransactionRequest;
import com.liuqitech.accountingassistant.dto.TransactionAndCategoryParseResult;
import com.liuqitech.accountingassistant.dto.TransactionDto;
import com.liuqitech.accountingassistant.dto.TransactionPageDto;
import com.liuqitech.accountingassistant.dto.TransactionParseRequest;
import com.liuqitech.accountingassistant.dto.TransactionParseResponse;
import com.liuqitech.accountingassistant.dto.TransactionTotalsDto;
import com.liuqitech.accountingassistant.dto.UndoImportResult;
import com.liuqitech.accountingassistant.dto.UpdateTransactionRequest;
import com.liuqitech.accountingassistant.entity.Account;
import com.liuqitech.accountingassistant.entity.Category;
import com.liuqitech.accountingassistant.entity.Tag;
import com.liuqitech.accountingassistant.entity.Transaction;
import com.liuqitech.accountingassistant.enums.TransactionType;
import com.liuqitech.accountingassistant.exception.BusinessException;
import com.liuqitech.accountingassistant.exception.ResourceNotFoundException;
import com.liuqitech.accountingassistant.mapper.TransactionMapper;
import com.liuqitech.accountingassistant.repository.AccountRepository;
import com.liuqitech.accountingassistant.repository.TransactionRepository;
import com.liuqitech.accountingassistant.repository.specification.TransactionSpecifications;
import com.liuqitech.accountingassistant.util.AppClock;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * 交易服务类。
 *
 * <p>注意：类上不加 @Transactional——解析类方法内的 AI 调用耗时可达数十秒甚至更久，
 * SQLite 单写者模型下不能让长事务占住池连接；只有真正写库的方法开方法级短事务
 * （同 {@link AnalysisChatService} 的做法）。</p>
 */
@Service
public class TransactionService {

    private static final Logger logger = LoggerFactory.getLogger(TransactionService.class);

    private final TransactionRepository transactionRepository;
    private final AIParserService aiParserService;
    private final CategoryService categoryService;
    private final CategoryCorrectionService categoryCorrectionService;
    private final TagService tagService;
    private final AccountService accountService;
    private final AccountRepository accountRepository;
    private final TransactionMapper transactionMapper;
    private final TransactionTemplate transactionTemplate;
    private final EntityManager entityManager;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final String configuredAiModelName;

    public TransactionService(TransactionRepository transactionRepository,
                              AIParserService aiParserService,
                              CategoryService categoryService,
                              CategoryCorrectionService categoryCorrectionService,
                              TagService tagService,
                              AccountService accountService,
                              AccountRepository accountRepository,
                              TransactionMapper transactionMapper,
                              TransactionTemplate transactionTemplate,
                              EntityManager entityManager,
                              JdbcTemplate jdbc,
                              ObjectMapper objectMapper,
                              @Value("${spring.ai.openai.chat.options.model:gpt-3.5-turbo}") String configuredAiModelName) {
        this.transactionRepository = transactionRepository;
        this.aiParserService = aiParserService;
        this.categoryService = categoryService;
        this.categoryCorrectionService = categoryCorrectionService;
        this.tagService = tagService;
        this.accountService = accountService;
        this.accountRepository = accountRepository;
        this.transactionMapper = transactionMapper;
        this.transactionTemplate = transactionTemplate;
        this.entityManager = entityManager;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.configuredAiModelName = configuredAiModelName;
    }
    
    /**
     * 仅解析交易文本（不保存）。
     * <p>不加事务：AI 调用（可长达数十秒）在无事务上下文执行；纠正记忆命中计数等
     * 写库动作由 {@link CategoryCorrectionService} 自身的方法级事务以短事务完成。</p>
     */
    public TransactionParseResponse parseTransactionOnly(TransactionParseRequest request, Long ledgerId) {
        logger.debug("解析交易文本 (ledger={})", ledgerId);
        String text = request.getText();

        ResolvedParse resolved = resolveTransactionFromText(text, ledgerId);
        TransactionAndCategoryParseResult parseResult = resolved.parseResult();
        Category category = resolved.category();

        TransactionParseResponse response = new TransactionParseResponse();
        response.setAmount(parseResult.getAmount());
        response.setType(parseResult.getType());
        response.setDescription(parseResult.getDescription());
        response.setOriginalText(text);
        response.setCategoryId(category.getId());
        response.setCategoryName(category.getName());

        if (category.getParent() != null) {
            response.setParentCategoryId(category.getParent().getId());
            response.setParentCategoryName(category.getParent().getName());
        }

        response.setTransactionDate(parseResult.getTransactionDate());
        response.setParsedMerchant(parseResult.getMerchant());
        response.setConfidenceScore(resolved.learnedFromHistory() ? LEARNED_CONFIDENCE : parseResult.getConfidence());
        response.setAiModelUsed(resolved.fallbackUsed() ? null : configuredAiModelName);
        response.setNote(parseResult.getNote());
        response.setRelatedUser(parseResult.getRelatedUser());

        // 记录「系统这一刻建议的分类」，保存时据此判断用户是否手动改了分类
        response.setAiSuggestedCategoryId(category.getId());
        response.setLearnedFromHistory(resolved.learnedFromHistory());
        response.setFallbackUsed(resolved.fallbackUsed());

        return response;
    }

    /**
     * 解析并创建交易记录。
     * <p>不加事务：AI 调用在无事务上下文执行；落库段经 {@link TransactionTemplate}
     * 显式短事务完成（同类内 this.createTransaction() 不走代理，方法级事务注解
     * 对自调用不生效，故用编程式事务包裹）。</p>
     */
    public TransactionParseResponse parseAndCreateTransaction(TransactionParseRequest request, Long ledgerId, String username) {
        logger.debug("解析并创建交易记录 (ledger={})", ledgerId);
        String text = request.getText();

        // 1. 与 parse-only 共用同一条「AI 解析→纠正记忆→关键词回退」管线
        ResolvedParse resolved = resolveTransactionFromText(text, ledgerId);
        TransactionAndCategoryParseResult parseResult = resolved.parseResult();
        Category category = resolved.category();

        // 2. 通过统一的普通交易写入入口创建，复用类型/分类/账户不变量校验
        TransactionCreationCommand command = new TransactionCreationCommand();
        command.setLedgerId(ledgerId);
        command.setUsername(username);
        command.setAmount(parseResult.getAmount());
        command.setType(parseResult.getType());
        command.setDescription(parseResult.getDescription());
        command.setOriginalText(text);
        command.setCategoryId(category.getId());
        command.setTransactionDate(parseResult.getTransactionDate());
        command.setParsedMerchant(parseResult.getMerchant());
        command.setConfidenceScore(resolved.learnedFromHistory() ? LEARNED_CONFIDENCE : parseResult.getConfidence());
        command.setAiModelUsed(resolved.fallbackUsed() ? null : configuredAiModelName);
        command.setNote(parseResult.getNote());
        command.setRelatedUser(parseResult.getRelatedUser());

        // 3. 落库进短事务
        Transaction savedTransaction = transactionTemplate.execute(status -> createTransaction(command));

        logger.info("交易记录创建成功: {}", savedTransaction);

        // 4. 转换为响应DTO
        TransactionParseResponse response = transactionMapper.toParseResponse(savedTransaction);
        response.setFallbackUsed(resolved.fallbackUsed());
        return response;
    }

    /** 纠正记忆命中时对外报告的置信度 */
    private static final BigDecimal LEARNED_CONFIDENCE = new BigDecimal("0.99");
    private static final BigDecimal MAX_PARSED_AMOUNT = new BigDecimal("9999999999999.99");

    /** 解析管线结果：抽取字段 + 解析出的分类 + 是否命中账本纠正记忆 */
    private record ResolvedParse(TransactionAndCategoryParseResult parseResult,
                                 Category category,
                                 boolean learnedFromHistory,
                                 boolean fallbackUsed) {
    }

    /** 原始解析结果及是否发生了 AI 降级。 */
    private record ParseAttempt(TransactionAndCategoryParseResult parseResult,
                                boolean fallbackUsed) {
    }

    /**
     * parse-only 与 parse+create 共用的解析管线：
     * AI 合并解析（失败回退规则抽取）→ 账本纠正记忆 → AI 分类校验 → 关键词规则回退。
     */
    private ResolvedParse resolveTransactionFromText(String text, Long ledgerId) {
        // 1. 一次 AI 调用同时完成抽取 + 分类（合并原两次调用，省一次网络往返）
        ParseAttempt attempt = doAIParseWithFallback(text);
        TransactionAndCategoryParseResult parseResult = attempt.parseResult();
        validateParsedTransaction(parseResult);

        // 2. 分类解析：先查账本纠正记忆，命中则覆盖；否则用 AI 分类（校验）；最后回退规则
        boolean learnedFromHistory = false;
        Optional<Category> categoryOpt = categoryCorrectionService.findCorrectedCategory(
                ledgerId, parseResult.getType(), parseResult.getMerchant(), parseResult.getDescription());
        if (categoryOpt.isPresent() && categoryOpt.get().getType() != parseResult.getType()) {
            logger.warn("忽略类型不匹配的历史分类纠正: categoryId={}, categoryType={}, transactionType={}",
                    categoryOpt.get().getId(), categoryOpt.get().getType(), parseResult.getType());
            categoryOpt = Optional.empty();
        }
        if (categoryOpt.isPresent()) {
            learnedFromHistory = true;
            logger.debug("命中历史纠正记忆，采用分类: {}", categoryOpt.get().getName());
        } else if (parseResult.getCategoryId() != null) {
            categoryOpt = categoryService.resolveAndValidateCategory(
                    parseResult.getCategoryId(), parseResult.getParentCategoryId(), parseResult.getType());
        }
        if (categoryOpt.isEmpty()) {
            categoryOpt = categoryService.findCategoryWithRules(
                    parseResult.getDescription(), parseResult.getType());
        }

        Category category = categoryOpt
                .orElseThrow(() -> new BusinessException("无法找到合适的分类"));
        return new ResolvedParse(parseResult, category, learnedFromHistory, attempt.fallbackUsed());
    }

    /** 在分类、纠正记忆及写库之前校验模型输出。明确业务拒绝不能再走金额规则降级。 */
    private void validateParsedTransaction(TransactionAndCategoryParseResult result) {
        if (result == null) {
            throw new BusinessException("未能识别这笔账，请补充金额、收支方向和交易内容", "PARSE_NEEDS_CLARIFICATION");
        }
        String status = result.getParseStatus();
        if (status != null) {
            switch (status) {
                case "READY" -> { }
                case "NEEDS_CLARIFICATION" -> throw new BusinessException(
                        "这笔账的信息还不够明确，请补充准确金额、收支方向和日期", "PARSE_NEEDS_CLARIFICATION");
                case "MULTIPLE_TRANSACTIONS" -> throw new BusinessException(
                        "一次只能解析一笔账，请将多笔收支分开输入", "PARSE_MULTIPLE_TRANSACTIONS");
                case "TRANSFER" -> throw new BusinessException(
                        "本人账户间转账请使用手动记账中的转账功能", "PARSE_TRANSFER");
                case "UNSUPPORTED_CURRENCY" -> throw new BusinessException(
                        "暂不支持外币记账，请提供实际人民币结算金额", "PARSE_UNSUPPORTED_CURRENCY");
                case "NOT_A_TRANSACTION" -> throw new BusinessException(
                        "请描述一笔已经发生的收支，并包含金额", "PARSE_NOT_A_TRANSACTION");
                default -> throw new BusinessException(
                        "未能确认解析结果，请重新描述这笔账或改为手动记账", "PARSE_NEEDS_CLARIFICATION");
            }
        }
        if (result.getType() == TransactionType.TRANSFER) {
            throw new BusinessException("本人账户间转账请使用手动记账中的转账功能", "PARSE_TRANSFER");
        }
        if (result.getType() != TransactionType.INCOME && result.getType() != TransactionType.EXPENSE) {
            throw new BusinessException("请明确这笔账是收入还是支出", "PARSE_NEEDS_CLARIFICATION");
        }
        BigDecimal amount = result.getAmount();
        if (amount == null || amount.signum() <= 0 || amount.compareTo(MAX_PARSED_AMOUNT) > 0
                || amount.stripTrailingZeros().scale() > 2) {
            throw new BusinessException("请输入大于0且不超过9999999999999.99的金额，最多保留两位小数", "PARSE_INVALID_AMOUNT");
        }
        LocalDate date = result.getTransactionDate();
        if (date == null || date.getYear() < 1 || date.getYear() > 9999) {
            throw new BusinessException("未能确认交易日期，请提供有效的年月日", "PARSE_INVALID_DATE");
        }
        if (result.getDescription() == null || result.getDescription().isBlank()) {
            throw new BusinessException("请补充这笔账的交易内容", "PARSE_NEEDS_CLARIFICATION");
        }
        result.setDescription(result.getDescription().trim());
    }

    /**
     * 保存已解析的交易记录
     */
    @Transactional
    public TransactionParseResponse saveTransaction(SaveTransactionRequest request, Long ledgerId, String username) {
        logger.debug("保存交易记录: {} (ledger={})", request, ledgerId);

        TransactionCreationCommand command = new TransactionCreationCommand();
        command.setLedgerId(ledgerId);
        command.setUsername(username);
        command.setAmount(request.getAmount());
        command.setType(request.getType());
        command.setDescription(request.getDescription());
        command.setOriginalText(request.getOriginalText());
        command.setCategoryId(request.getCategoryId());
        command.setTransactionDate(request.getTransactionDate());
        command.setParsedMerchant(request.getParsedMerchant());
        command.setConfidenceScore(request.getConfidenceScore());
        command.setAiModelUsed(request.getAiModelUsed());
        command.setNote(request.getNote());
        command.setRelatedUser(request.getRelatedUser());
        command.setAccountId(request.getAccountId());

        // Validate all tags before inserting anything; transaction and tags commit atomically.
        command.setTags(tagService.findAllByIdsAndLedger(request.getTagIds(), ledgerId));

        Transaction savedTransaction = createTransaction(command);
        logger.info("交易记录保存成功: {}", savedTransaction);

        // 捕获分类纠正：用户最终分类与系统初次建议不一致 = 用户手动改了分类，记入账本纠正记忆
        Long aiSuggestedCategoryId = request.getAiSuggestedCategoryId();
        Long finalCategoryId = request.getCategoryId();
        if (aiSuggestedCategoryId != null && finalCategoryId != null
                && !aiSuggestedCategoryId.equals(finalCategoryId)) {
            categoryCorrectionService.recordCorrection(
                    ledgerId,
                    username,
                    request.getType(),
                    request.getParsedMerchant(),
                    request.getDescription(),
                    request.getOriginalText(),
                    finalCategoryId,
                    savedTransaction.getCategory(),
                    aiSuggestedCategoryId);
        }

        return transactionMapper.toParseResponse(savedTransaction);
    }

    /**
     * 创建普通交易的内部复用入口。手动记账、周期账单等写入路径都走这里，
     * 避免重复实现分类快照、账户校验和标签关联。
     */
    @Transactional
    public Transaction createTransaction(TransactionCreationCommand command) {
        Category category = requireRegularCategory(command.getCategoryId(), command.getType());

        Transaction transaction = new Transaction();
        transaction.setAmount(command.getAmount());
        transaction.setType(command.getType());
        transaction.setDescription(command.getDescription());
        transaction.setOriginalText(command.getOriginalText());
        applyCategory(transaction, category);
        transaction.setTransactionDate(command.getTransactionDate());
        transaction.setParsedMerchant(command.getParsedMerchant());
        transaction.setParsedAmount(command.getAmount());
        transaction.setConfidenceScore(command.getConfidenceScore());
        transaction.setAiModelUsed(command.getAiModelUsed());
        transaction.setNote(command.getNote());
        transaction.setRelatedUser(command.getRelatedUser());
        transaction.setLedgerId(command.getLedgerId());
        transaction.setCreatedBy(command.getUsername());
        transaction.setRecurringBillId(command.getRecurringBillId());
        transaction.setRecurringOccurrenceDate(command.getRecurringOccurrenceDate());
        transaction.setCounterAccountId(null);
        applyAccount(transaction, command.getAccountId(), command.getLedgerId());
        transaction.setTags(command.getTags());
        return transactionRepository.save(transaction);
    }
    
    /**
     * 获取交易记录列表（按账本过滤）
     */
    @Transactional(readOnly = true)
    public PageResponseDto<TransactionDto> getTransactions(Long ledgerId, Pageable pageable) {
        logger.debug("获取账本 {} 的交易记录列表", ledgerId);

        // 使用 Specification 动态查询
        Specification<Transaction> spec = TransactionSpecifications.byLedger(ledgerId);

        // 如果没有指定排序，默认按 ID 降序
        if (!pageable.getSort().isSorted()) {
            pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                    Sort.by(Sort.Direction.DESC, "id"));
        }

        Page<Transaction> transactions = transactionRepository.findAll(spec, pageable);
        return toPageResponse(transactions);
    }

    /**
     * 根据ID获取交易记录（限定当前账本，跨账本视为不存在）
     */
    @Transactional(readOnly = true)
    public Optional<TransactionDto> getTransactionById(Long id, Long ledgerId) {
        return getTransactionById(id, ledgerId, false);
    }

    /** Returns a transaction in the ledger, optionally including soft-deleted rows. */
    @Transactional(readOnly = true)
    public Optional<TransactionDto> getTransactionById(Long id, Long ledgerId, boolean includeDeleted) {
        logger.debug("根据ID获取交易记录: {} (ledger={})", id, ledgerId);
        return transactionRepository.findById(id)
                .filter(t -> ledgerId.equals(t.getLedgerId()) && (includeDeleted || t.getDeletedAt() == null))
                .map(transactionMapper::toDto);
    }

    /**
     * 更新交易记录（限定当前账本；角色权限由拦截器保证为 EDITOR 及以上）
     */
    @Transactional
    public Optional<TransactionDto> updateTransaction(Long id, UpdateTransactionRequest request, Long ledgerId) {
        logger.debug("账本 {} 更新交易记录: {} -> {}", ledgerId, id, request);

        Optional<Transaction> transaction = transactionRepository.findById(id);
        if (transaction.isEmpty() || !ledgerId.equals(transaction.get().getLedgerId())) {
            return Optional.empty();
        }

        return transaction.map(existingTransaction -> {
            if (existingTransaction.getType() == TransactionType.TRANSFER) {
                throw new BusinessException("转账不能通过普通交易接口修改，请使用转账专用功能");
            }
            checkExpectedVersion(existingTransaction, request.getExpectedVersion());

            Category managedCategory = requireRegularCategory(request.getCategoryId(), request.getType());
            Set<Tag> updatedTags = request.getTagIds() == null ? null
                    : tagService.findAllByIdsAndLedger(request.getTagIds(), ledgerId);
            updateExistingTransaction(existingTransaction, request, managedCategory);
            applyAccount(existingTransaction, request.getAccountId(), ledgerId);
            if (updatedTags != null) existingTransaction.setTags(updatedTags);
            existingTransaction.setCounterAccountId(null);
            Transaction savedTransaction = transactionRepository.saveAndFlush(existingTransaction);
            logger.info("交易记录更新成功: {}", savedTransaction);
            return transactionMapper.toDto(savedTransaction);
        });
    }

    /**
     * 删除/恢复的结果：changed=false 表示记录不存在或状态已符合目标；
     * transaction 仅在请求带 expectedVersion 时返回，供客户端拿到新版本号。
     */
    public record MutationResult(boolean changed, TransactionDto transaction) {
        static MutationResult unchanged() { return new MutationResult(false, null); }
    }

    /**
     * 删除交易记录（软删除，限定当前账本；角色权限由拦截器保证为 EDITOR 及以上）
     */
    @Transactional
    public MutationResult deleteTransaction(Long id, Long ledgerId, Long expectedVersion) {
        logger.debug("账本 {} 软删除交易记录: {}", ledgerId, id);

        Optional<Transaction> transactionOpt = validateTransactionAccess(id, ledgerId);
        if (transactionOpt.isEmpty()) {
            return MutationResult.unchanged();
        }

        Transaction t = transactionOpt.get();
        if (t.getDeletedAt() != null) {
            logger.warn("交易记录 {} 已被删除", id);
            return MutationResult.unchanged();
        }
        checkExpectedVersion(t, expectedVersion);

        t.setDeletedAt(AppClock.now());
        Transaction saved = transactionRepository.saveAndFlush(t);
        logger.info("交易记录软删除成功: {}", id);
        return new MutationResult(true, expectedVersion == null ? null : transactionMapper.toDto(saved));
    }

    /**
     * 恢复已删除的交易记录（撤销删除）
     */
    @Transactional
    public MutationResult restoreTransaction(Long id, Long ledgerId, Long expectedVersion) {
        logger.debug("账本 {} 恢复交易记录: {}", ledgerId, id);

        Optional<Transaction> transactionOpt = validateTransactionAccess(id, ledgerId);
        if (transactionOpt.isEmpty()) {
            return MutationResult.unchanged();
        }

        Transaction t = transactionOpt.get();
        if (t.getDeletedAt() == null) {
            logger.warn("交易记录 {} 未被删除，无需恢复", id);
            return MutationResult.unchanged();
        }
        checkExpectedVersion(t, expectedVersion);

        t.setDeletedAt(null);
        Transaction saved = transactionRepository.saveAndFlush(t);
        logger.info("交易记录恢复成功: {}", id);
        return new MutationResult(true, expectedVersion == null ? null : transactionMapper.toDto(saved));
    }

    /** 带版本号写入时，先确认用户看到的内容仍是最新版本。 */
    private void checkExpectedVersion(Transaction transaction, Long expectedVersion) {
        if (expectedVersion == null) {
            return;
        }
        if (!expectedVersion.equals(transaction.getVersion())) {
            throw new BusinessException("交易已经变更，请刷新后核对最新内容", "VERSION_CONFLICT");
        }
    }

    /**
     * 校验交易记录访问权限（限定当前账本）
     */
    private Optional<Transaction> validateTransactionAccess(Long id, Long ledgerId) {
        return transactionRepository.findById(id)
                .filter(t -> ledgerId.equals(t.getLedgerId()));
    }
    
    /**
     * 根据日期范围获取交易记录（按账本过滤）
     */
    @Transactional(readOnly = true)
    public PageResponseDto<TransactionDto> getTransactionsByDateRange(Long ledgerId, LocalDate startDate, LocalDate endDate, Pageable pageable) {
        logger.debug("获取账本 {} 在日期范围 {} - {} 的交易记录", ledgerId, startDate, endDate);

        // 使用 Specification 动态查询
        Specification<Transaction> spec = TransactionSpecifications.byLedger(ledgerId)
                .and(TransactionSpecifications.byDateRange(startDate, endDate));

        // 如果没有指定排序，默认按 ID 降序
        if (!pageable.getSort().isSorted()) {
            pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                    Sort.by(Sort.Direction.DESC, "id"));
        }

        Page<Transaction> transactions = transactionRepository.findAll(spec, pageable);
        return toPageResponse(transactions);
    }

    /**
     * 根据筛选条件查询交易记录（带分页，支持关键词搜索）
     * 使用 JPA Specification 实现动态查询
     */
    @Transactional(readOnly = true)
    public PageResponseDto<TransactionDto> queryTransactions(Long ledgerId, String keyword, TransactionType type, LocalDate startDate, LocalDate endDate, List<Long> tagIds, String createdBy, Long categoryId, Long accountId, String merchant, BigDecimal minAmount, BigDecimal maxAmount, Pageable pageable) {
        return queryTransactions(ledgerId, keyword, type, startDate, endDate, tagIds, createdBy, categoryId,
                accountId, merchant, minAmount, maxAmount, pageable, null, false, false);
    }

    /**
     * 带回收站、仅收支与全量汇总的交易列表。
     *
     * @param status      active（默认）/ deleted（回收站）/ all
     * @param cashFlowOnly 未指定类型时只返回 INCOME+EXPENSE，排除转账
     * @param summaries   返回筛选范围内（不只当前页）的笔数与收支合计，以及当前页各日期的整日合计
     */
    @Transactional(readOnly = true)
    public TransactionPageDto queryTransactions(Long ledgerId, String keyword, TransactionType type,
            LocalDate startDate, LocalDate endDate, List<Long> tagIds, String createdBy, Long categoryId,
            Long accountId, String merchant, BigDecimal minAmount, BigDecimal maxAmount, Pageable pageable,
            String status, boolean cashFlowOnly, boolean summaries) {
        logger.debug("查询账本 {} 的交易记录，筛选条件 - 关键词: {}, 类型: {}, 状态: {}, 仅收支: {}, 日期范围: {} - {}, 标签: {}, 创建人: {}, 分类: {}, 账户: {}, 商家: {}, 金额: {} - {}, 汇总: {}",
                ledgerId, keyword, type, status, cashFlowOnly, startDate, endDate, tagIds, createdBy,
                categoryId, accountId, merchant, minAmount, maxAmount, summaries);

        String scope = status == null || status.isBlank() ? "active" : status;
        if (!"active".equals(scope) && !"deleted".equals(scope) && !"all".equals(scope)) {
            throw new BusinessException("交易状态须为 active、deleted 或 all");
        }
        boolean includeDeleted = "all".equals(scope);
        boolean onlyDeleted = "deleted".equals(scope);

        validateQueryFilters(ledgerId, accountId, minAmount, maxAmount);
        List<TransactionType> types = type != null ? List.of(type)
                : cashFlowOnly ? List.of(TransactionType.INCOME, TransactionType.EXPENSE) : null;
        Specification<Transaction> spec = TransactionSpecifications.buildQuery(
                ledgerId, keyword, types, startDate, endDate, tagIds, createdBy, categoryId,
                accountId, merchant, minAmount, maxAmount, includeDeleted, onlyDeleted);

        // 如果没有指定排序，默认按 ID 降序
        if (!pageable.getSort().isSorted()) {
            pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                    Sort.by(Sort.Direction.DESC, "id"));
        }

        Page<Transaction> transactions = transactionRepository.findAll(spec, pageable);
        List<TransactionDto> content = transactions.getContent().stream()
                .map(transactionMapper::toDto)
                .collect(Collectors.toList());

        TransactionPageDto page = new TransactionPageDto(content, transactions.getTotalElements(),
                transactions.getTotalPages(), transactions.getSize(), transactions.getNumber(),
                transactions.isFirst(), transactions.isLast());
        if (!summaries) {
            return page;
        }

        Map<String, TransactionTotalsDto> days = new LinkedHashMap<>();
        for (Transaction transaction : transactions.getContent()) {
            days.computeIfAbsent(transaction.getTransactionDate().toString(), key -> new TransactionTotalsDto());
        }
        TransactionTotalsDto totals = summarizeTransactions(spec, days);
        int size = transactions.getSize();
        int totalPages = size > 0 ? (int) ((totals.getCount() + size - 1) / size) : 0;
        boolean first = transactions.getNumber() == 0;
        boolean last = totalPages == 0 || transactions.getNumber() >= totalPages - 1;
        page.setTotalElements(totals.getCount());
        page.setTotalPages(totalPages);
        page.setFirst(first);
        page.setLast(last);
        page.setTotals(totals);
        page.setDaySummaries(days);
        return page;
    }

    /** 按筛选条件聚合全部匹配行（不受分页限制），page 中出现过的日期分别累计整日合计。 */
    private TransactionTotalsDto summarizeTransactions(Specification<Transaction> spec,
                                                       Map<String, TransactionTotalsDto> days) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Object[]> query = cb.createQuery(Object[].class);
        Root<Transaction> root = query.from(Transaction.class);
        Predicate predicate = spec.toPredicate(root, query, cb);
        query.multiselect(root.get("transactionDate"), root.get("type"),
                cb.sum(root.get("amount")), cb.count(root));
        if (predicate != null) {
            query.where(predicate);
        }
        query.groupBy(root.get("transactionDate"), root.get("type"));

        TransactionTotalsDto totals = new TransactionTotalsDto();
        LocalDate today = AppClock.today();
        for (Object[] row : entityManager.createQuery(query).getResultList()) {
            LocalDate date = toLocalDate(row[0]);
            TransactionType type = toTransactionType(row[1]);
            BigDecimal amount = toAmount(row[2]);
            long count = ((Number) row[3]).longValue();
            boolean future = date != null && date.isAfter(today);
            totals.add(type, amount, count, future);
            TransactionTotalsDto day = date == null ? null : days.get(date.toString());
            if (day != null) {
                day.add(type, amount, count, future);
            }
        }
        return totals;
    }

    private static LocalDate toLocalDate(Object value) {
        if (value instanceof LocalDate date) return date;
        return value == null ? null : LocalDate.parse(value.toString());
    }

    private static TransactionType toTransactionType(Object value) {
        if (value instanceof TransactionType type) return type;
        return value == null ? null : TransactionType.valueOf(value.toString());
    }

    private static BigDecimal toAmount(Object value) {
        if (value instanceof BigDecimal amount) return amount;
        if (value instanceof Number number) return new BigDecimal(number.toString());
        return BigDecimal.ZERO;
    }

    /** Paginated details matching the exact filters used by structured analysis. */
    @Transactional(readOnly = true)
    public PageResponseDto<TransactionDto> queryAnalysisTransactions(Long ledgerId,
            com.liuqitech.accountingassistant.dto.analysis.NormalizedAnalysisQuery query, Pageable pageable) {
        return queryAnalysisTransactions(ledgerId, query, pageable, false, false);
    }

    /** Paginated analysis/MCP details with explicit soft-delete scope. */
    @Transactional(readOnly = true)
    public PageResponseDto<TransactionDto> queryAnalysisTransactions(Long ledgerId,
            com.liuqitech.accountingassistant.dto.analysis.NormalizedAnalysisQuery query, Pageable pageable,
            boolean includeDeleted, boolean onlyDeleted) {
        var filters = query.filters();
        validateQueryFilters(ledgerId, filters.accountId(), filters.minAmount(), filters.maxAmount());
        Specification<Transaction> spec = TransactionSpecifications.buildQuery(ledgerId, null, query.transactionType(),
                query.period().start(), query.period().end(), filters.tagIds(), null, filters.categoryId(),
                filters.accountId(), filters.merchant(), filters.minAmount(), filters.maxAmount(), includeDeleted, onlyDeleted)
                .and(TransactionSpecifications.analysisKeyword(filters.keyword()));
        return toPageResponse(transactionRepository.findAll(spec, pageable));
    }

    /**
     * 导出账本所有交易记录为CSV
     */
    @Transactional(readOnly = true)
    public String exportTransactionsToCSV(Long ledgerId) {
        logger.debug("导出账本 {} 的所有交易记录", ledgerId);
        // JOIN FETCH tags，避免遍历 t.getTags() 时逐条懒加载 N+1
        List<Transaction> transactions = transactionRepository.findAllWithTagsByLedgerIdOrderByIdDesc(ledgerId);
        return buildCSV(transactions, accountService.getAccountNameMap(ledgerId));
    }

    /**
     * 导出账本交易记录为CSV（带筛选条件）
     * <p>无任何筛选时走 1 参 JOIN FETCH 全量路径，单次查询取交易 + tags；
     * 有筛选时走 Specification 动态查询（tags 由全局 batch_fetch 批量化）。</p>
     */
    @Transactional(readOnly = true)
    public String exportTransactionsToCSV(Long ledgerId, TransactionType type, LocalDate startDate, LocalDate endDate, List<Long> tagIds, String createdBy, Long categoryId, Long accountId, String merchant, BigDecimal minAmount, BigDecimal maxAmount) {
        logger.debug("导出账本 {} 的交易记录，筛选条件 - 类型: {}, 日期范围: {} - {}, 标签: {}, 创建人: {}, 分类: {}, 账户: {}, 商家: {}, 金额: {} - {}",
                ledgerId, type, startDate, endDate, tagIds, createdBy, categoryId, accountId, merchant, minAmount, maxAmount);

        validateQueryFilters(ledgerId, accountId, minAmount, maxAmount);
        if (type == null && startDate == null && endDate == null && (tagIds == null || tagIds.isEmpty())
                && (createdBy == null || createdBy.isBlank()) && categoryId == null
                && accountId == null && (merchant == null || merchant.isBlank())
                && minAmount == null && maxAmount == null) {
            return exportTransactionsToCSV(ledgerId);
        }

        List<Transaction> transactions = queryTransactionsForExport(
                ledgerId, type, startDate, endDate, tagIds, createdBy, categoryId,
                accountId, merchant, minAmount, maxAmount);
        return buildCSV(transactions, accountService.getAccountNameMap(ledgerId));
    }

    /**
     * 根据筛选条件查询交易记录（不分页，用于导出）
     * 使用 JPA Specification 实现动态查询
     */
    private List<Transaction> queryTransactionsForExport(Long ledgerId, TransactionType type, LocalDate startDate, LocalDate endDate, List<Long> tagIds, String createdBy, Long categoryId, Long accountId, String merchant, BigDecimal minAmount, BigDecimal maxAmount) {
        Specification<Transaction> spec = TransactionSpecifications.buildQuery(
                ledgerId, null, type, startDate, endDate, tagIds, createdBy, categoryId,
                accountId, merchant, minAmount, maxAmount);

        // 按 ID 降序排序
        Sort sort = Sort.by(Sort.Direction.DESC, "id");

        return transactionRepository.findAll(spec, sort);
    }

    private void validateQueryFilters(Long ledgerId, Long accountId, BigDecimal minAmount, BigDecimal maxAmount) {
        if (accountId != null && !accountRepository.existsByIdAndLedgerId(accountId, ledgerId)) {
            throw new BusinessException("账户不属于当前账本");
        }
        if (minAmount != null && maxAmount != null && minAmount.compareTo(maxAmount) > 0) {
            throw new BusinessException("最小金额不能大于最大金额");
        }
    }

    /**
     * 构建CSV内容（使用 Apache Commons CSV）
     */
    private String buildCSV(List<Transaction> transactions, Map<Long, String> accountNames) {
        DateTimeFormatter dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        DateTimeFormatter dateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

        try (StringWriter writer = new StringWriter();
             CSVPrinter csvPrinter = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader("ID", "交易日期", "类型", "金额", "描述", "原始文本", "分类", "父分类",
                               "商户", "备注", "相关人员", "置信度", "AI模型", "创建人", "创建时间", "更新时间", "标签", "账户", "转入账户")
                     .get())) {

            for (Transaction t : transactions) {
                // 标签列（逗号分隔）
                String tagsStr = "";
                if (t.getTags() != null && !t.getTags().isEmpty()) {
                    tagsStr = t.getTags().stream()
                            .map(Tag::getName)
                            .sorted()
                            .map(this::neutralizeCsvFormula)
                            .collect(Collectors.joining(","));
                }

                String accountName = t.getAccountId() == null ? "" : accountNames.getOrDefault(t.getAccountId(), "");
                String counterAccountName = t.getCounterAccountId() == null ? "" : accountNames.getOrDefault(t.getCounterAccountId(), "");

                csvPrinter.printRecord(
                        t.getId(),
                        t.getTransactionDate().format(dateFormatter),
                        t.getType().toString(),
                        t.getAmount().toString(),
                        neutralizeCsvFormula(t.getDescription()),
                        neutralizeCsvFormula(t.getOriginalText()),
                        t.getCategory() != null ? t.getCategory() : "",
                        t.getParentCategoryName() != null ? t.getParentCategoryName() : "",
                        t.getParsedMerchant() != null ? neutralizeCsvFormula(t.getParsedMerchant()) : "",
                        t.getNote() != null ? neutralizeCsvFormula(t.getNote()) : "",
                        t.getRelatedUser() != null ? neutralizeCsvFormula(t.getRelatedUser()) : "",
                        t.getConfidenceScore() != null ? t.getConfidenceScore().toString() : "",
                        t.getAiModelUsed() != null ? t.getAiModelUsed() : "",
                        t.getCreatedBy() != null ? t.getCreatedBy() : "",
                        t.getCreatedAt() != null ? t.getCreatedAt().format(dateTimeFormatter) : "",
                        t.getUpdatedAt() != null ? t.getUpdatedAt().format(dateTimeFormatter) : "",
                        tagsStr,
                        accountName,
                        counterAccountName
                );
            }

            csvPrinter.flush();
            return writer.toString();

        } catch (IOException e) {
            logger.error("生成CSV失败", e);
            throw new BusinessException("生成CSV失败: " + e.getMessage());
        }
    }

    /**
     * 中和 CSV 公式注入：用户可控文本以 =、+、-、@、Tab、CR 开头时加前导单引号，
     * 防止导出文件在 Excel/WPS 中被当公式执行（CSV Injection）。
     * 金额等数字列由代码格式化输出、不经过此处，保证「导出→再导入」可往返。
     */
    private String neutralizeCsvFormula(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + value;
        }
        return value;
    }

    /**
     * 更新现有交易记录
     */
    private void updateExistingTransaction(Transaction existing, UpdateTransactionRequest request, Category managedCategory) {
        existing.setAmount(request.getAmount());
        existing.setType(request.getType());
        existing.setDescription(request.getDescription());
        existing.setTransactionDate(request.getTransactionDate());
        existing.setParsedMerchant(request.getParsedMerchant());
        existing.setNote(request.getNote());
        existing.setRelatedUser(request.getRelatedUser());

        if (managedCategory != null) {
            applyCategory(existing, managedCategory);
        }
    }

    private Category requireRegularCategory(Long categoryId, TransactionType type) {
        if (type == null) {
            throw new BusinessException("交易类型不能为空");
        }
        if (type == TransactionType.TRANSFER) {
            throw new BusinessException("转账必须使用转账专用接口");
        }
        if (categoryId == null) {
            throw new BusinessException("分类不能为空");
        }

        Category category = categoryService.getCategoryEntityById(categoryId)
                .orElseThrow(() -> new BusinessException("分类不存在: " + categoryId));
        if (category.getType() != type) {
            throw new BusinessException("分类类型与交易类型不一致");
        }
        return category;
    }

    private void applyCategory(Transaction transaction, Category category) {
        transaction.setCategoryEntity(category);
    }

    private PageResponseDto<TransactionDto> toPageResponse(Page<Transaction> transactions) {
        List<TransactionDto> content = transactions.getContent().stream()
                .map(transactionMapper::toDto)
                .collect(Collectors.toList());
        return PageResponseDto.from(transactions, content);
    }

    /**
     * 校验并设置交易关联账户；accountId 为空表示不关联/解除关联。
     */
    private void applyAccount(Transaction transaction, Long accountId, Long ledgerId) {
        if (accountId == null) {
            transaction.setAccountId(null);
            return;
        }
        accountService.requireAccountInLedger(ledgerId, accountId);
        transaction.setAccountId(accountId);
    }

    /**
     * 更新交易的标签（限定当前账本；角色权限由拦截器保证为 EDITOR 及以上）
     */
    @Transactional
    public void updateTransactionTags(Long ledgerId, Long transactionId, List<Long> tagIds, Long expectedVersion) {
        logger.debug("账本 {} 更新交易 {} 的标签", ledgerId, transactionId);

        Transaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new ResourceNotFoundException("交易记录不存在: " + transactionId));

        // 跨账本按不存在处理（404），不暴露其他账本资源的存在性
        if (!ledgerId.equals(transaction.getLedgerId())) {
            throw new ResourceNotFoundException("交易记录不存在: " + transactionId);
        }
        checkExpectedVersion(transaction, expectedVersion);

        // 批量查询所有标签并校验归属（避免N+1查询）
        Set<Tag> tags = tagService.findAllByIdsAndLedger(tagIds, ledgerId);

        transaction.setTags(tags);
        transactionRepository.saveAndFlush(transaction);
        logger.info("账本 {} 更新交易 {} 的标签成功，共 {} 个标签", ledgerId, transactionId, tags.size());
    }

    /**
     * CSV 导入（使用 Apache Commons CSV）。整体保持单事务：任一行失败仅记入错误列表，
     * 成功行照常入库（与既有语义一致）。
     */
    public ImportResult importTransactionsFromCSV(Long ledgerId, String username, MultipartFile file) {
        return importTransactionsFromCSV(ledgerId, username, file, null);
    }

    @Transactional
    public ImportResult importTransactionsFromCSV(Long ledgerId, String username, MultipartFile file, String batchId) {
        return importTransactionsFromCSV(ledgerId, username, file, batchId, ImportMode.IMPORT, false, null);
    }

    /** 导入模式：旧客户端直接导入、核对预览（不落库）、确认预览结果。 */
    public enum ImportMode { IMPORT, PREVIEW, CONFIRM }

    /**
     * 可重试的 CSV 导入：同一 batchId 再次提交时，只处理上次失败的行走完全一致，
     * 已成功的行直接跳过；行数、顺序或已成功行内容有变化则拒绝整批
     * （IMPORT_CONFLICT），避免重复入账。
     *
     * <p>新增行默认跳过疑似重复（同账本同日同内容的已有交易或本文件前文新增行），
     * 除非显式允许重复。PREVIEW 会完整执行校验与计数，但在事务结束时整体回滚，
     * 不产生任何持久化变更；CONFIRM 必须携带预览返回的令牌，防止预览后数据变化。
     * 批次确认后写入撤销回执，可由 undoImport 仅撤销本次新增的交易。</p>
     */
    @Transactional
    public ImportResult importTransactionsFromCSV(Long ledgerId, String username, MultipartFile file, String batchId,
                                                  ImportMode mode, boolean allowDuplicates, String submittedPreviewToken) {
        ImportMode importMode = mode == null ? ImportMode.IMPORT : mode;
        boolean preview = importMode == ImportMode.PREVIEW;
        boolean confirm = importMode == ImportMode.CONFIRM;
        logger.info("用户 {} 向账本 {} 导入交易记录 CSV{}", username, ledgerId,
                batchId == null || batchId.isBlank() ? "" : "（批次 " + batchId + "）");

        ImportResult result = new ImportResult();
        List<ImportResult.ImportError> errors = new ArrayList<>();
        List<ImportResult.ImportDuplicate> duplicates = new ArrayList<>();
        int created = 0, updated = 0, skipped = 0, duplicateCount = 0;
        String batch = batchId == null ? "" : batchId.trim().toLowerCase(Locale.ROOT);
        if ((preview || confirm) && batch.isEmpty()) {
            throw new BusinessException("请提供导入批次");
        }
        if (!batch.isEmpty() && !batch.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            throw new BusinessException("导入批次标识必须为UUID");
        }
        String receiptKey = batch.isEmpty() ? null : "csv:" + batch;
        List<String> hashes = new ArrayList<>();
        boolean retry = false;
        if (receiptKey != null) {
            List<String> saved = jdbc.query(
                    "SELECT response_json FROM transaction_save_receipts "
                            + "WHERE ledger_id = ? AND username = ? AND client_request_id = ?",
                    (rs, rowNum) -> rs.getString(1), ledgerId, username, receiptKey);
            if (!saved.isEmpty() && saved.get(0) != null && !saved.get(0).isBlank()) {
                retry = true;
                try {
                    hashes = new ArrayList<>(Arrays.asList(objectMapper.readValue(saved.get(0), String[].class)));
                } catch (JsonProcessingException e) {
                    throw new IllegalStateException("无法读取 CSV 导入批次回执", e);
                }
            }
        }

        String confirmReceiptKey = null;
        String confirmFingerprint = null;
        byte[] contentBytes = null;
        if (confirm) {
            if (submittedPreviewToken == null || submittedPreviewToken.length() != 64) {
                throw new BusinessException("请重新预览后再确认导入。", "IMPORT_CONFLICT");
            }
            contentBytes = readCsvBytes(file);
            try {
                confirmFingerprint = sha256Hex(objectMapper.writeValueAsString(
                        List.of(batch, allowDuplicates, sha256Hex(contentBytes))));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("无法计算 CSV 确认指纹", e);
            }
            confirmReceiptKey = "csv-confirm:" + submittedPreviewToken;
            ImportResult replayed = replayImport(ledgerId, username, confirmReceiptKey, confirmFingerprint);
            if (replayed != null) {
                return replayed;
            }
        }

        List<RowPlan> plan = new ArrayList<>();
        List<CsvCreatedRow> changes = new ArrayList<>();
        DuplicateIndex duplicateIndex = new DuplicateIndex();
        Map<Long, Integer> newRows = new HashMap<>();

        String content = decodeCsvContent(contentBytes != null ? contentBytes : readCsvBytes(file));

        // 使用 Apache Commons CSV 解析
        try (CSVParser csvParser = CSVParser.parse(new StringReader(content),
                CSVFormat.DEFAULT.builder()
                        .setHeader()
                        .setSkipHeaderRecord(true)
                        .setIgnoreEmptyLines(true)
                        .setTrim(true)
                        .get())) {

            // 校验必需列
            List<String> requiredHeaders = Arrays.asList("ID", "交易日期", "类型", "金额", "描述", "原始文本", "创建人");
            for (String required : requiredHeaders) {
                if (!csvParser.getHeaderMap().containsKey(required)) {
                    throw new BusinessException("CSV 缺少必需列: " + required);
                }
            }

            // 预载分类/标签/账户映射，循环内查内存 Map，消除逐行查库
            CategoryService.CategoryNameIndex categoryIndex = categoryService.buildCategoryNameIndex();
            Map<String, Tag> tagCache = tagService.preloadTagMap(ledgerId);
            Map<String, Long> accountIdByName = new HashMap<>();
            accountService.getAccountNameMap(ledgerId).forEach((id, name) -> accountIdByName.put(name, id));

            List<String> headerNames = csvParser.getHeaderNames();
            int total = 0;
            for (CSVRecord record : csvParser) {
                total++;
                int rowNum = total + 1; // CSV 行号（含表头）
                String hash = null;
                RowPlan rowPlan = null;
                if (receiptKey != null) {
                    if (!retry) {
                        hashes.add(null);
                    }
                    if (total > hashes.size()) {
                        throw importBatchChanged();
                    }
                    try {
                        hash = sha256Hex(objectMapper.writeValueAsString(
                                List.of(headerNames, record.toList())));
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("无法计算 CSV 批次行指纹", e);
                    }
                    rowPlan = new RowPlan(hash);
                    plan.add(rowPlan);
                    String previous = hashes.get(total - 1);
                    if (previous != null) {
                        if (!previous.equals(hash)) {
                            throw importBatchChanged();
                        }
                        rowPlan.action = "skip";
                        skipped++;
                        continue;
                    }
                }
                boolean wasUpdate = getCSVValue(record, "ID") != null;
                try {
                    Transaction transaction = processCSVRecord(
                            ledgerId, username, record, rowNum, categoryIndex, tagCache, accountIdByName);

                    String fingerprint = null;
                    if (!allowDuplicates && !wasUpdate) {
                        fingerprint = csvFingerprint(transaction);
                        Long duplicateId = duplicateIndex.find(
                                ledgerId, transaction.getTransactionDate(), fingerprint);
                        if (duplicateId != null) {
                            duplicateCount++;
                            skipped++;
                            if (duplicates.size() < 1000) {
                                duplicates.add(new ImportResult.ImportDuplicate(
                                        rowNum, duplicateId, newRows.getOrDefault(duplicateId, 0),
                                        transaction.getTransactionDate().toString(),
                                        formatImportAmount(transaction.getAmount()),
                                        transaction.getDescription()));
                            }
                            if (rowPlan != null) {
                                rowPlan.action = "duplicate";
                                Integer sourceRow = newRows.get(duplicateId);
                                if (sourceRow != null) {
                                    // 本批次内新增行的数据库 id 在预览回滚后可能变化，
                                    // 令牌改用稳定的文件行号标识重复来源。
                                    rowPlan.sourceRow = sourceRow;
                                } else {
                                    rowPlan.id = duplicateId;
                                }
                            }
                            continue;
                        }
                    }

                    applyCSVRecordTags(transaction, ledgerId, username, record, tagCache);
                    boolean isNew = transaction.getId() == null;
                    Transaction saved = transactionRepository.saveAndFlush(transaction);
                    if (isNew) {
                        created++;
                        newRows.put(saved.getId(), rowNum);
                        if (!batch.isEmpty()) {
                            changes.add(new CsvCreatedRow(saved.getId(), saved.getVersion()));
                        }
                        if (!allowDuplicates) {
                            duplicateIndex.remember(saved.getTransactionDate(),
                                    fingerprint != null ? fingerprint : csvFingerprint(saved), saved.getId());
                        }
                        if (rowPlan != null) {
                            rowPlan.action = "create";
                        }
                    } else {
                        updated++;
                        duplicateIndex.clear();
                        if (rowPlan != null) {
                            rowPlan.action = "update";
                            rowPlan.id = saved.getId();
                            rowPlan.version = saved.getVersion();
                        }
                    }
                    if (receiptKey != null) {
                        hashes.set(total - 1, hash);
                    }

                } catch (Exception e) {
                    errors.add(new ImportResult.ImportError(rowNum, "", e.getMessage()));
                    logger.warn("导入第 {} 行失败: {}", rowNum, e.getMessage());
                }
            }

            result.setTotalRows(total);
            result.setCreatedCount(created);
            result.setUpdatedCount(updated);
            result.setSkippedCount(skipped);
            result.setDuplicateCount(duplicateCount);
            result.setDuplicates(duplicates);
            result.setErrorCount(errors.size());
            result.setErrors(errors);

            if (receiptKey != null) {
                if (hashes.size() != total) {
                    throw importBatchChanged();
                }
                if (preview || confirm) {
                    String token = computePreviewToken(ledgerId, username, batch, allowDuplicates, plan);
                    if (preview) {
                        result.setPreviewToken(token);
                        logger.info("CSV 预览完成（未写入）: 总 {} 行, 新增 {}, 更新 {}, 跳过 {}, 重复 {}, 失败 {}",
                                total, created, updated, skipped, duplicateCount, errors.size());
                        TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                        return result;
                    }
                    if (!token.equals(submittedPreviewToken)) {
                        throw new BusinessException("文件或账单已变动，本次未导入。请重新预览。", "IMPORT_CONFLICT");
                    }
                }
                if (!changes.isEmpty()) {
                    String undoId = UUID.randomUUID().toString();
                    String changesJson;
                    try {
                        changesJson = objectMapper.writeValueAsString(changes);
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("无法保存 CSV 导入撤销记录", e);
                    }
                    jdbc.update("INSERT INTO transaction_save_receipts "
                                    + "(ledger_id, username, client_request_id, request_hash, response_json) "
                                    + "VALUES (?, ?, ?, ?, ?)",
                            ledgerId, username, "csv-undo:" + undoId, sha256Hex(changesJson), changesJson);
                    result.setUndoId(undoId);
                }
                if (confirm) {
                    result.setReceiptId(submittedPreviewToken);
                    result.setBatchId(batch);
                    result.setImportedAt(AppClock.now().format(
                            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")));
                    String payload;
                    try {
                        payload = objectMapper.writeValueAsString(result);
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("无法保存 CSV 导入确认回执", e);
                    }
                    jdbc.update("INSERT INTO transaction_save_receipts "
                                    + "(ledger_id, username, client_request_id, request_hash, response_json) "
                                    + "VALUES (?, ?, ?, ?, ?)",
                            ledgerId, username, confirmReceiptKey, confirmFingerprint, payload);
                }
                String json;
                try {
                    json = objectMapper.writeValueAsString(hashes);
                } catch (JsonProcessingException e) {
                    throw new IllegalStateException("无法保存 CSV 导入批次回执", e);
                }
                String hash = sha256Hex(json);
                int changed = jdbc.update("UPDATE transaction_save_receipts "
                                + "SET request_hash = ?, response_json = ? "
                                + "WHERE ledger_id = ? AND username = ? AND client_request_id = ?",
                        hash, json, ledgerId, username, receiptKey);
                if (changed == 0) {
                    jdbc.update("INSERT INTO transaction_save_receipts "
                                    + "(ledger_id, username, client_request_id, request_hash, response_json) "
                                    + "VALUES (?, ?, ?, ?, ?)",
                            ledgerId, username, receiptKey, hash, json);
                }
            }

            logger.info("导入完成: 总 {} 行, 新增 {}, 更新 {}, 跳过 {}, 重复 {}, 失败 {}",
                    total, created, updated, skipped, duplicateCount, errors.size());

            return result;

        } catch (IOException e) {
            logger.error("解析CSV文件失败", e);
            throw new BusinessException("解析CSV文件失败: " + e.getMessage());
        }
    }

    /**
     * 撤销一次批次导入新增的交易（仅新增行，已更新的行保持原样）。
     * 回执记录每笔新增交易的 id 与创建时版本；只要有一笔已被修改或删除就整批拒绝，
     * 不产生部分撤销。成功后回执清空，重复调用返回 0。
     */
    @Transactional
    public UndoImportResult undoImport(Long ledgerId, String username, String undoId) {
        if (undoId == null || !undoId.matches(
                "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) {
            throw new BusinessException("无效的导入撤销编号");
        }
        String receiptKey = "csv-undo:" + undoId;
        List<String> payloads = jdbc.query(
                "SELECT response_json FROM transaction_save_receipts "
                        + "WHERE ledger_id = ? AND username = ? AND client_request_id = ?",
                (rs, rowNum) -> rs.getString(1), ledgerId, username, receiptKey);
        if (payloads.isEmpty() || payloads.get(0) == null) {
            throw new ResourceNotFoundException("未找到可撤销的导入记录");
        }
        List<CsvCreatedRow> changes;
        try {
            changes = objectMapper.readValue(payloads.get(0), new TypeReference<List<CsvCreatedRow>>() {});
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法读取 CSV 导入撤销记录", e);
        }
        for (CsvCreatedRow row : changes) {
            Transaction transaction = row.getId() == null ? null
                    : transactionRepository.findById(row.getId()).orElse(null);
            if (transaction == null
                    || !ledgerId.equals(transaction.getLedgerId())
                    || transaction.getDeletedAt() != null
                    || row.getVersion() == null
                    || !row.getVersion().equals(transaction.getVersion())) {
                throw new BusinessException(
                        "新增交易已被修改或删除，本次未撤销任何交易。请在账单中逐笔核对。", "IMPORT_CONFLICT");
            }
            transaction.setDeletedAt(AppClock.now());
            transactionRepository.saveAndFlush(transaction);
        }
        String empty = "[]";
        jdbc.update("UPDATE transaction_save_receipts SET response_json = ?, request_hash = ? "
                        + "WHERE ledger_id = ? AND username = ? AND client_request_id = ?",
                empty, sha256Hex(empty), ledgerId, username, receiptKey);
        logger.info("用户 {} 在账本 {} 撤销导入 {}：移入最近删除 {} 笔", username, ledgerId, undoId, changes.size());
        return new UndoImportResult(changes.size());
    }

    /**
     * 当前用户在本账本最近 10 次已确认的 CSV 导入回执（仅本人可见，按最新在前）。
     */
    @Transactional(readOnly = true)
    public List<ImportReceipt> getImportHistory(Long ledgerId, String username) {
        String order = isSqlite() ? " ORDER BY rowid DESC" : " ORDER BY created_at DESC";
        List<String> payloads = jdbc.query(
                "SELECT response_json FROM transaction_save_receipts "
                        + "WHERE ledger_id = ? AND username = ? AND client_request_id LIKE 'csv-confirm:%'"
                        + order + " LIMIT 10",
                (rs, rowNum) -> rs.getString(1), ledgerId, username);
        List<ImportReceipt> history = new ArrayList<>();
        for (String payload : payloads) {
            ImportResult stored = readImportResult(payload);
            ImportReceipt receipt = new ImportReceipt();
            receipt.setReceiptId(stored.getReceiptId());
            receipt.setBatchId(stored.getBatchId());
            receipt.setImportedAt(stored.getImportedAt());
            receipt.setTotalRows(stored.getTotalRows());
            receipt.setCreatedCount(stored.getCreatedCount());
            receipt.setUpdatedCount(stored.getUpdatedCount());
            receipt.setSkippedCount(stored.getSkippedCount());
            receipt.setDuplicateCount(stored.getDuplicateCount());
            receipt.setErrorCount(stored.getErrorCount());
            if (isImportUndone(ledgerId, username, stored.getUndoId())) {
                receipt.setUndone(true);
            } else {
                receipt.setUndoId(stored.getUndoId());
            }
            history.add(receipt);
        }
        return history;
    }

    /**
     * 确认请求重放：同一预览令牌 + 相同批次/查重策略/文件内容返回原确认结果；
     * 内容不同则拒绝，避免网络重试造成误判或重复写入。
     */
    private ImportResult replayImport(Long ledgerId, String username, String receiptKey, String fingerprint) {
        List<String[]> rows = jdbc.query(
                "SELECT request_hash, response_json FROM transaction_save_receipts "
                        + "WHERE ledger_id = ? AND username = ? AND client_request_id = ?",
                (rs, rowNum) -> new String[]{rs.getString(1), rs.getString(2)},
                ledgerId, username, receiptKey);
        if (rows.isEmpty()) {
            return null;
        }
        if (!fingerprint.equals(rows.get(0)[0])) {
            throw new BusinessException("确认内容与原批次不符，请重新预览。", "IMPORT_CONFLICT");
        }
        ImportResult stored = readImportResult(rows.get(0)[1]);
        if (isImportUndone(ledgerId, username, stored.getUndoId())) {
            stored.setUndoId(null);
            stored.setUndone(true);
        }
        return stored;
    }

    private ImportResult readImportResult(String payload) {
        try {
            return objectMapper.readValue(payload, ImportResult.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法读取 CSV 导入确认回执", e);
        }
    }

    private boolean isImportUndone(Long ledgerId, String username, String undoId) {
        if (undoId == null || undoId.isBlank()) {
            return false;
        }
        List<String> payloads = jdbc.query(
                "SELECT response_json FROM transaction_save_receipts "
                        + "WHERE ledger_id = ? AND username = ? AND client_request_id = ?",
                (rs, rowNum) -> rs.getString(1), ledgerId, username, "csv-undo:" + undoId);
        return !payloads.isEmpty() && payloads.get(0) != null && "[]".equals(payloads.get(0).trim());
    }

    private boolean isSqlite() {
        try {
            jdbc.queryForObject("SELECT sqlite_version()", String.class);
            return true;
        } catch (DataAccessException e) {
            return false;
        }
    }

    private String computePreviewToken(Long ledgerId, String username, String batch,
                                       boolean allowDuplicates, List<RowPlan> plan) {
        List<Map<String, Object>> encodedPlan = new ArrayList<>();
        for (RowPlan row : plan) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("hash", row.hash);
            entry.put("action", row.action == null ? "" : row.action);
            entry.put("id", row.id == null ? 0L : row.id);
            entry.put("version", row.version == null ? 0L : row.version);
            entry.put("sourceRow", row.sourceRow == null ? 0 : row.sourceRow);
            encodedPlan.add(entry);
        }
        List<Object> payload = new ArrayList<>();
        payload.add(ledgerId);
        payload.add(username);
        payload.add(batch);
        payload.add(allowDuplicates);
        payload.add(encodedPlan);
        try {
            return sha256Hex(objectMapper.writeValueAsString(payload));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法计算 CSV 预览令牌", e);
        }
    }

    /** 疑似重复指纹：同账本同日金额、分类、账户、类型、描述、原文、商户、备注、相关人员完全一致。 */
    private String csvFingerprint(Transaction transaction) {
        return csvFingerprint(
                amountCents(transaction.getAmount()),
                transaction.getCategoryId() == null ? 0L : transaction.getCategoryId(),
                transaction.getAccountId() == null ? 0L : transaction.getAccountId(),
                transaction.getCounterAccountId() == null ? 0L : transaction.getCounterAccountId(),
                transaction.getType() == null ? "" : transaction.getType().name(),
                transaction.getDescription(), transaction.getOriginalText(),
                transaction.getParsedMerchant(), transaction.getNote(), transaction.getRelatedUser());
    }

    private String csvFingerprint(long amountCents, long categoryId, long accountId, long counterAccountId,
                                  String type, String description, String originalText,
                                  String parsedMerchant, String note, String relatedUser) {
        List<Object> values = List.of(
                amountCents, categoryId, accountId, counterAccountId, type,
                nullToEmpty(description), nullToEmpty(originalText), nullToEmpty(parsedMerchant),
                nullToEmpty(note), nullToEmpty(relatedUser));
        try {
            return sha256Hex(objectMapper.writeValueAsString(values));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法计算 CSV 行指纹", e);
        }
    }

    private static long amountCents(BigDecimal amount) {
        return amount == null ? 0L
                : amount.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String formatImportAmount(BigDecimal amount) {
        return amount == null ? "" : amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    /** 按日缓存的已有交易指纹，用于在一次导入内查重；更新行成功后失效重建。 */
    private final class DuplicateIndex {
        private final Map<String, Map<String, Long>> matches = new HashMap<>();

        Long find(Long ledgerId, LocalDate date, String fingerprint) {
            String dayKey = date.toString();
            Map<String, Long> day = matches.get(dayKey);
            if (day == null) {
                day = new HashMap<>();
                Map<String, Long> currentDay = day;
                jdbc.query("SELECT id, amount, category_id, account_id, counter_account_id, type, description, "
                                + "original_text, parsed_merchant, note, related_user FROM transactions "
                                + "WHERE ledger_id = ? AND deleted_at IS NULL AND transaction_date = ? "
                                + "ORDER BY id DESC",
                        (rs, rowNum) -> {
                            currentDay.put(csvFingerprint(
                                    amountCents(rs.getBigDecimal("amount")),
                                    rs.getLong("category_id"),
                                    rs.getLong("account_id"),
                                    rs.getLong("counter_account_id"),
                                    nullToEmpty(rs.getString("type")),
                                    rs.getString("description"),
                                    rs.getString("original_text"),
                                    rs.getString("parsed_merchant"),
                                    rs.getString("note"),
                                    rs.getString("related_user")), rs.getLong("id"));
                            return null;
                        },
                        ledgerId, dayKey);
                matches.put(dayKey, day);
            }
            return day.get(fingerprint);
        }

        void remember(LocalDate date, String fingerprint, Long id) {
            matches.computeIfAbsent(date.toString(), key -> new HashMap<>()).put(fingerprint, id);
        }

        void clear() {
            matches.clear();
        }
    }

    private static final class RowPlan {
        private final String hash;
        private String action = "";
        private Long id;
        private Long version;
        private Integer sourceRow;

        private RowPlan(String hash) {
            this.hash = hash;
        }
    }

    public static final class CsvCreatedRow {
        private Long id;
        private Long version;

        public CsvCreatedRow() {}

        public CsvCreatedRow(Long id, Long version) {
            this.id = id;
            this.version = version;
        }

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public Long getVersion() {
            return version;
        }

        public void setVersion(Long version) {
            this.version = version;
        }
    }

    private BusinessException importBatchChanged() {
        return new BusinessException(
                "原批次的行数、顺序或已成功的行有变动，本次未导入。请只修正失败行，或另建批次。",
                "IMPORT_CONFLICT");
    }

    private static String sha256Hex(String value) {
        return sha256Hex(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256Hex(byte[] data) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private byte[] readCsvBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            logger.error("读取CSV文件失败", e);
            throw new BusinessException("读取CSV文件失败: " + e.getMessage());
        }
    }

    /**
     * 解码 CSV 文件内容：带 UTF-8 BOM 时按 UTF-8；否则先按 UTF-8 严格解码
     * （CodingErrorAction.REPORT），失败回退 GBK 严格解码。两者都失败宁可报错，
     * 也不把替换字符（乱码）静默写进数据库。
     */
    private String decodeCsvContent(byte[] bytes) {
        boolean hasUtf8Bom = bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF;
        if (hasUtf8Bom) {
            return strictDecode(bytes, 3, StandardCharsets.UTF_8)
                    .orElseThrow(() -> new BusinessException("CSV 文件带 UTF-8 BOM 但内容不是有效的 UTF-8 编码"));
        }

        return strictDecode(bytes, 0, StandardCharsets.UTF_8)
                .or(() -> strictDecode(bytes, 0, Charset.forName("GBK")))
                .orElseThrow(() -> new BusinessException("无法识别 CSV 文件编码，请使用 UTF-8 或 GBK 编码保存后重试"));
    }

    /** 按指定字符集严格解码（非法字节直接判失败，不产生替换字符） */
    private Optional<String> strictDecode(byte[] bytes, int offset, Charset charset) {
        CharsetDecoder decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return Optional.of(decoder.decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset)).toString());
        } catch (CharacterCodingException e) {
            return Optional.empty();
        }
    }

    /**
     * 处理 CSV 记录（使用 CSVRecord）。分类/标签/账户均查预载映射，不逐行查库。
     */
    private Transaction processCSVRecord(Long ledgerId, String username, CSVRecord record, int rowNum,
                                         CategoryService.CategoryNameIndex categoryIndex,
                                         Map<String, Tag> tagCache,
                                         Map<String, Long> accountIdByName) {
        // 1. 提取 ID（决定是新增还是更新）
        String idStr = getCSVValue(record, "ID");
        Long id = null;
        Transaction transaction = null;

        if (idStr != null && !idStr.isEmpty()) {
            try {
                id = Long.parseLong(idStr);
                transaction = transactionRepository.findById(id).orElse(null);

                if (transaction == null) {
                    throw new BusinessException("ID " + id + " 不存在");
                }

                if (!ledgerId.equals(transaction.getLedgerId())) {
                    throw new BusinessException("无权限修改 ID " + id + " 的记录（属于其他账本）");
                }
            } catch (NumberFormatException e) {
                throw new BusinessException("ID 格式错误: " + idStr);
            }
        }

        // 2. 如果是新增，创建新对象（归属当前账本，记录录入人）
        if (transaction == null) {
            transaction = new Transaction();
            transaction.setLedgerId(ledgerId);
            transaction.setCreatedBy(username);
        }

        // 3. 解析必需字段
        String dateStr = getCSVValue(record, "交易日期");
        if (dateStr == null || dateStr.isEmpty()) {
            throw new BusinessException("交易日期不能为空");
        }
        LocalDate transactionDate = LocalDate.parse(dateStr.split(" ")[0]);
        transaction.setTransactionDate(transactionDate);

        String typeStr = getCSVValue(record, "类型");
        if (typeStr == null || typeStr.isEmpty()) {
            throw new BusinessException("类型不能为空");
        }
        TransactionType type = TransactionType.valueOf(typeStr);
        transaction.setType(type);

        String amountStr = getCSVValue(record, "金额");
        if (amountStr == null || amountStr.isEmpty()) {
            throw new BusinessException("金额不能为空");
        }
        BigDecimal amount = new BigDecimal(amountStr);
        transaction.setAmount(amount);

        String description = getCSVValue(record, "描述");
        if (description == null || description.isEmpty()) {
            throw new BusinessException("描述不能为空");
        }
        transaction.setDescription(description);

        String originalText = getCSVValue(record, "原始文本");
        if (originalText == null || originalText.isEmpty()) {
            throw new BusinessException("原始文本不能为空");
        }
        transaction.setOriginalText(originalText);

        // 4. 解析可选字段
        updateIfPresent(transaction::setNote, getCSVValue(record, "备注"));
        updateIfPresent(transaction::setRelatedUser, getCSVValue(record, "相关人员"));
        updateIfPresent(transaction::setParsedMerchant, getCSVValue(record, "商户"));

        // 5. 解析分类（转账行不需要业务分类，统一挂系统「转账」哨兵分类）
        if (type == TransactionType.TRANSFER) {
            transaction.setCategoryEntity(categoryService.getTransferCategory());
        } else {
            String categoryName = getCSVValue(record, "分类");
            String parentCategoryName = getCSVValue(record, "父分类");

            if (categoryName != null && !categoryName.isEmpty()) {
                Category category = categoryIndex.find(parentCategoryName, categoryName, type);
                if (category == null) {
                    logger.warn("第 {} 行: 未找到分类 {}/{}, 保留原分类", rowNum, parentCategoryName, categoryName);
                } else {
                    transaction.setCategoryEntity(category);
                }
            }

            if (transaction.getId() == null && transaction.getCategoryId() == null && transaction.getCategoryEntity() == null) {
                throw new BusinessException("新增记录必须提供分类");
            }

            // 类型一致校验（对齐 createTransaction/updateTransaction 不变量）：
            // 更新分支「保留原分类」时，行类型与既有分类类型不一致的行计为错误，不再静默落库
            Category effectiveCategory = transaction.getCategoryEntity();
            if (effectiveCategory != null && effectiveCategory.getType() != type) {
                throw new BusinessException("分类类型与交易类型不一致: 分类「" + effectiveCategory.getName()
                        + "」为 " + effectiveCategory.getType() + "，行类型为 " + type);
            }
        }

        // 7. 解析账户（可选）：有值则按名关联，账户不存在时自动建为 OTHER 类型
        String accountName = getCSVValue(record, "账户");
        if (accountName != null) {
            transaction.setAccountId(resolveAccountId(ledgerId, username, accountName, accountIdByName));
        }

        // 8. 转账行解析转入账户（counter_account_id）
        if (type == TransactionType.TRANSFER) {
            String counterAccountName = getCSVValue(record, "转入账户");
            if (counterAccountName != null) {
                transaction.setCounterAccountId(resolveAccountId(ledgerId, username, counterAccountName, accountIdByName));
            }
        } else {
            transaction.setCounterAccountId(null);
        }

        return transaction;
    }

    /** 解析并关联 CSV 行的标签（放在查重之后，避免被跳过的重复行创建新标签）。 */
    private void applyCSVRecordTags(Transaction transaction, Long ledgerId, String username,
                                    CSVRecord record, Map<String, Tag> tagCache) {
        String tagsStr = getCSVValue(record, "标签");
        if (tagsStr != null) {
            if (tagsStr.isEmpty()) {
                transaction.setTags(new HashSet<>());
            } else {
                Set<Tag> tags = tagService.parseTags(ledgerId, username, tagsStr, tagCache);
                transaction.setTags(tags);
            }
        }
    }

    /**
     * 按名称解析账户 ID：先查预载映射，未命中才建新账户并回填映射复用。
     */
    private Long resolveAccountId(Long ledgerId, String username, String accountName, Map<String, Long> accountIdByName) {
        Long accountId = accountIdByName.get(accountName);
        if (accountId == null) {
            Account account = accountService.getOrCreateAccount(ledgerId, username, accountName);
            accountId = account.getId();
            accountIdByName.put(accountName, accountId);
        }
        return accountId;
    }

    /**
     * 从 CSVRecord 安全获取值
     */
    private String getCSVValue(CSVRecord record, String columnName) {
        if (!record.isMapped(columnName)) {
            return null;
        }
        String value = record.get(columnName);
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    /**
     * 有值才更新
     */
    private void updateIfPresent(Consumer<String> setter, String value) {
        if (value != null && !value.isEmpty()) {
            setter.accept(value);
        }
    }

    /**
     * AI 解析（含降级回退到规则解析）。
     * AI 成功时返回的 result 含 categoryId；规则降级时 categoryId 为 null，由调用方补齐。
     */
    private ParseAttempt doAIParseWithFallback(String text) {
        String treeText = categoryService.getFullCategoryTreeText();
        try {
            return new ParseAttempt(aiParserService.parseTransactionAndCategory(text, treeText), false);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            logger.warn("合并 AI 解析失败，回退到规则解析，异常类型: {}", e.getClass().getSimpleName());
            return new ParseAttempt(
                    new TransactionAndCategoryParseResult(aiParserService.parseWithSimpleRules(text)),
                    true
            );
        }
    }
}
