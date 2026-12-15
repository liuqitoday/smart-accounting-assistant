package com.liuqitech.accountingassistant.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.liuqitech.accountingassistant.entity.Account;
import com.liuqitech.accountingassistant.entity.Category;
import com.liuqitech.accountingassistant.entity.Ledger;
import com.liuqitech.accountingassistant.entity.LedgerMember;
import com.liuqitech.accountingassistant.entity.Transaction;
import com.liuqitech.accountingassistant.entity.User;
import com.liuqitech.accountingassistant.enums.AccountType;
import com.liuqitech.accountingassistant.enums.LedgerRole;
import com.liuqitech.accountingassistant.enums.TransactionType;
import com.liuqitech.accountingassistant.repository.AccountRepository;
import com.liuqitech.accountingassistant.repository.CategoryRepository;
import com.liuqitech.accountingassistant.repository.LedgerMemberRepository;
import com.liuqitech.accountingassistant.repository.LedgerRepository;
import com.liuqitech.accountingassistant.repository.TransactionRepository;
import com.liuqitech.accountingassistant.repository.UserRepository;
import com.liuqitech.accountingassistant.util.AppClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:transactiondb",
        "spring.sql.init.mode=never"
})
@Transactional
@WithMockUser(username = TransactionIntegrationTest.USERNAME)
class TransactionIntegrationTest {

    static final String USERNAME = "transaction_user";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TransactionRepository transactionRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private LedgerRepository ledgerRepository;
    @Autowired
    private LedgerMemberRepository ledgerMemberRepository;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private com.liuqitech.accountingassistant.service.CategoryService categoryService;
    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    private Long ledgerId;
    private Category expenseCategory;
    private Category incomeCategory;
    private Category transferCategory;

    @BeforeEach
    void setUp() {
        Ledger ledger = ledgerRepository.save(new Ledger("集成测试账本", USERNAME));
        ledgerId = ledger.getId();
        ledgerMemberRepository.save(new LedgerMember(ledgerId, USERNAME, LedgerRole.OWNER));

        User user = new User();
        user.setUsername(USERNAME);
        user.setPassword("unused-test-password");
        user.setDefaultLedgerId(ledgerId);
        userRepository.save(user);

        expenseCategory = category("测试支出", TransactionType.EXPENSE);
        incomeCategory = category("测试收入", TransactionType.INCOME);
        transferCategory = category("转账", TransactionType.TRANSFER);
    }

    @Test
    void authenticatedUserCanReadCategories() throws Exception {
        mockMvc.perform(get("/api/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").isArray());
    }

    @Test
    void regularTransactionWithMatchingCategoryCanBeSaved() throws Exception {
        mockMvc.perform(post("/api/transactions/save")
                        .with(csrf())
                        .header("X-Ledger-Id", ledgerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saveRequest(TransactionType.EXPENSE, expenseCategory.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.type").value("EXPENSE"))
                .andExpect(jsonPath("$.data.categoryId").value(expenseCategory.getId()));

        assertThat(transactionRepository.findAll()).hasSize(1);
    }

    @Test
    void regularTransactionRejectsCategoryWithDifferentType() throws Exception {
        mockMvc.perform(post("/api/transactions/save")
                        .with(csrf())
                        .header("X-Ledger-Id", ledgerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saveRequest(TransactionType.EXPENSE, incomeCategory.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("分类类型与交易类型不一致")));

        assertThat(transactionRepository.findAll()).isEmpty();
    }

    @Test
    void regularTransactionEndpointRejectsTransfer() throws Exception {
        mockMvc.perform(post("/api/transactions/save")
                        .with(csrf())
                        .header("X-Ledger-Id", ledgerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(saveRequest(TransactionType.TRANSFER, transferCategory.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("转账必须使用转账专用接口")));

        assertThat(transactionRepository.findAll()).isEmpty();
    }

    @Test
    void regularUpdateEndpointRejectsExistingTransferWithoutMutatingIt() throws Exception {
        Transaction transfer = new Transaction();
        transfer.setLedgerId(ledgerId);
        transfer.setCreatedBy(USERNAME);
        transfer.setAmount(new BigDecimal("88.00"));
        transfer.setType(TransactionType.TRANSFER);
        transfer.setDescription("测试转账");
        transfer.setOriginalText("测试转账");
        transfer.setCategoryEntity(transferCategory);
        transfer.setTransactionDate(LocalDate.of(2026, 7, 10));
        transfer.setAccountId(101L);
        transfer.setCounterAccountId(102L);
        transfer = transactionRepository.saveAndFlush(transfer);

        Map<String, Object> update = Map.of(
                "amount", "99.00",
                "type", "EXPENSE",
                "description", "不应生效",
                "transactionDate", "2026-07-10",
                "categoryId", expenseCategory.getId()
        );

        mockMvc.perform(put("/api/transactions/{id}", transfer.getId())
                        .with(csrf())
                        .header("X-Ledger-Id", ledgerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(update)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("转账不能通过普通交易接口修改")));

        Transaction unchanged = transactionRepository.findById(transfer.getId()).orElseThrow();
        assertThat(unchanged.getType()).isEqualTo(TransactionType.TRANSFER);
        assertThat(unchanged.getAmount()).isEqualByComparingTo("88.00");
        assertThat(unchanged.getAccountId()).isEqualTo(101L);
        assertThat(unchanged.getCounterAccountId()).isEqualTo(102L);
    }

    @Test
    void listBindsAccountMerchantAndAmountFilters() throws Exception {
        Account coffeeAccount = account("支付宝");
        Account otherAccount = account("银行卡");
        Transaction coffee = seededTransaction("咖啡拿铁", "咖啡", "68.00", coffeeAccount.getId());
        seededTransaction("午餐盒饭", "食堂", "30.00", otherAccount.getId());

        mockMvc.perform(get("/api/transactions")
                        .header("X-Ledger-Id", ledgerId)
                        .param("accountId", String.valueOf(coffeeAccount.getId()))
                        .param("merchant", "咖啡")
                        .param("minAmount", "50.00")
                        .param("maxAmount", "100.00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(coffee.getId()))
                .andExpect(jsonPath("$.data.content[0].parsedMerchant").value("咖啡"));
    }

    @Test
    void exportBindsAccountMerchantAndAmountFilters() throws Exception {
        Account coffeeAccount = account("支付宝");
        Account otherAccount = account("银行卡");
        seededTransaction("咖啡拿铁", "咖啡", "68.00", coffeeAccount.getId());
        seededTransaction("午餐盒饭", "食堂", "30.00", otherAccount.getId());

        String csv = mockMvc.perform(get("/api/transactions/export")
                        .header("X-Ledger-Id", ledgerId)
                        .param("accountId", String.valueOf(coffeeAccount.getId()))
                        .param("merchant", "咖啡")
                        .param("minAmount", "50.00")
                        .param("maxAmount", "100.00"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(csv).contains("咖啡");
        assertThat(csv).doesNotContain("食堂");
    }

    @Test
    void upgradedCsvRoundTripPreservesChineseQuotesCommasAndNewlines() throws Exception {
        String description = "咖啡,\"拿铁\"\n与早餐";
        Transaction original = seededTransaction(description, "咖啡店", "68.50", account("支付宝").getId());
        byte[] exported = mockMvc.perform(get("/api/transactions/export").header("X-Ledger-Id", ledgerId))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        mockMvc.perform(multipart("/api/transactions/import")
                        .file(new MockMultipartFile("file", "transactions.csv", "text/csv", exported))
                        .header("X-Ledger-Id", ledgerId).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalRows").value(1))
                .andExpect(jsonPath("$.data.updatedCount").value(1))
                .andExpect(jsonPath("$.data.errorCount").value(0));
        Transaction roundTrip = transactionRepository.findById(original.getId()).orElseThrow();
        assertThat(roundTrip.getDescription()).isEqualTo(description);
        assertThat(roundTrip.getAmount()).isEqualByComparingTo("68.50");
    }

    @Test
    void listRejectsCrossLedgerAccountId() throws Exception {
        mockMvc.perform(get("/api/transactions")
                        .header("X-Ledger-Id", ledgerId)
                        .param("accountId", "999999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void listRejectsMinAmountGreaterThanMaxAmount() throws Exception {
        mockMvc.perform(get("/api/transactions")
                        .header("X-Ledger-Id", ledgerId)
                        .param("minAmount", "100.00")
                        .param("maxAmount", "50.00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void accountListSeparatesCurrentAndProjectedBalances() throws Exception {
        Account account = account("预计余额账户");
        account.setInitialBalance(new BigDecimal("100.00"));
        accountRepository.saveAndFlush(account);
        LocalDate today = AppClock.today();
        seededDatedTransaction("今日支出", TransactionType.EXPENSE, "20.00", account.getId(), today, expenseCategory);
        seededDatedTransaction("未来支出", TransactionType.EXPENSE, "30.00", account.getId(), today.plusDays(1), expenseCategory);

        String body = mockMvc.perform(get("/api/accounts").header("X-Ledger-Id", ledgerId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        com.fasterxml.jackson.databind.JsonNode row = null;
        for (com.fasterxml.jackson.databind.JsonNode candidate : objectMapper.readTree(body).path("data")) {
            if (candidate.path("id").asLong() == account.getId()) {
                row = candidate;
                break;
            }
        }
        assertThat(row).isNotNull();
        assertThat(row.path("currentBalance").decimalValue()).isEqualByComparingTo("80.00");
        assertThat(row.path("projectedBalance").decimalValue()).isEqualByComparingTo("50.00");
    }

    @Test
    void listSummariesCoverWholeFilterAndKeepTransfersOutOfIncomeExpense() throws Exception {
        Account account = account("汇总账户");
        Account counter = account("汇总转入");
        LocalDate today = AppClock.today();
        seededDatedTransaction("今日收入", TransactionType.INCOME, "100.00", account.getId(), today, incomeCategory);
        seededDatedTransaction("今日支出", TransactionType.EXPENSE, "20.00", account.getId(), today, expenseCategory);
        seededDatedTransaction("昨日支出", TransactionType.EXPENSE, "30.00", account.getId(), today.minusDays(1), expenseCategory);
        seededDatedTransaction("明日支出", TransactionType.EXPENSE, "5.00", account.getId(), today.plusDays(1), expenseCategory);
        Transaction transfer = seededDatedTransaction("转账", TransactionType.TRANSFER, "50.00",
                account.getId(), today, transferCategory);
        transfer.setCounterAccountId(counter.getId());
        transactionRepository.saveAndFlush(transfer);

        mockMvc.perform(get("/api/transactions")
                        .header("X-Ledger-Id", ledgerId)
                        .param("summaries", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(5))
                .andExpect(jsonPath("$.data.totals.count").value(5))
                .andExpect(jsonPath("$.data.totals.income").value(100.0))
                // 转账 50 不计入收入/支出，但计入笔数
                .andExpect(jsonPath("$.data.totals.expense").value(55.0))
                .andExpect(jsonPath("$.data.totals.future").value(1))
                .andExpect(jsonPath("$.data.daySummaries['" + today + "'].income").value(100.0))
                .andExpect(jsonPath("$.data.daySummaries['" + today + "'].expense").value(20.0));

        mockMvc.perform(get("/api/transactions")
                        .header("X-Ledger-Id", ledgerId)
                        .param("cashFlowOnly", "1")
                        .param("summaries", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(4))
                .andExpect(jsonPath("$.data.totals.count").value(4))
                .andExpect(jsonPath("$.data.totals.income").value(100.0))
                .andExpect(jsonPath("$.data.totals.expense").value(55.0));
    }

    @Test
    void trashScopeListsOnlySoftDeletedRows() throws Exception {
        Transaction transaction = seededTransaction("待删除", "待删除", "12.00", account("回收站账户").getId());

        mockMvc.perform(delete("/api/transactions/{id}", transaction.getId())
                        .with(csrf())
                        .header("X-Ledger-Id", ledgerId))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/transactions").header("X-Ledger-Id", ledgerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));

        mockMvc.perform(get("/api/transactions")
                        .header("X-Ledger-Id", ledgerId)
                        .param("status", "deleted"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(transaction.getId()));
    }

    @Test
    void versionedMutationsAdvanceVersionAndRejectStaleWrites() throws Exception {
        Transaction transaction = seededTransaction("版本测试", "版本测试", "12.00", account("版本账户").getId());
        long initial = transaction.getVersion();

        Map<String, Object> update = Map.of(
                "amount", "45.00",
                "type", "EXPENSE",
                "description", "版本测试已更新",
                "transactionDate", "2026-08-10",
                "categoryId", expenseCategory.getId(),
                "expectedVersion", initial);
        String response = mockMvc.perform(put("/api/transactions/{id}", transaction.getId())
                        .with(csrf())
                        .header("X-Ledger-Id", ledgerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(update)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.amount").value(45.0))
                .andReturn().getResponse().getContentAsString();
        long updated = objectMapper.readTree(response).path("data").path("version").asLong();
        assertThat(updated).isGreaterThan(initial);

        mockMvc.perform(put("/api/transactions/{id}", transaction.getId())
                        .with(csrf())
                        .header("X-Ledger-Id", ledgerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(update)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("VERSION_CONFLICT"));

        mockMvc.perform(post("/api/transactions/{id}/tags", transaction.getId())
                        .with(csrf())
                        .header("X-Ledger-Id", ledgerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "tagIds", java.util.List.of(), "expectedVersion", initial))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("VERSION_CONFLICT"));

        String deletedBody = mockMvc.perform(delete("/api/transactions/{id}", transaction.getId())
                        .with(csrf())
                        .header("X-Ledger-Id", ledgerId)
                        .param("expectedVersion", String.valueOf(updated)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletedAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        long deleted = objectMapper.readTree(deletedBody).path("data").path("version").asLong();
        assertThat(deleted).isGreaterThan(updated);

        mockMvc.perform(post("/api/transactions/{id}/restore", transaction.getId())
                        .with(csrf())
                        .header("X-Ledger-Id", ledgerId)
                        .param("expectedVersion", String.valueOf(updated)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("VERSION_CONFLICT"));

        mockMvc.perform(post("/api/transactions/{id}/restore", transaction.getId())
                        .with(csrf())
                        .header("X-Ledger-Id", ledgerId)
                        .param("expectedVersion", String.valueOf(deleted)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletedAt").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void csvBatchRetrySkipsSuccessfulRowsAndRejectsChangedOnes() throws Exception {
        Category parent = category("导入父分类", TransactionType.EXPENSE);
        Category child = new Category();
        child.setName("导入餐饮");
        child.setLevel(2);
        child.setType(TransactionType.EXPENSE);
        child.setParent(parent);
        categoryRepository.saveAndFlush(child);
        // 同一持久化上下文里新建的 parent 的 children 仍是空已初始化集合，join fetch 不会回填；
        // 清空后让导入流程从数据库重新加载分类树。
        entityManager.clear();

        assertThat(categoryService.buildCategoryNameIndex()
                .find("导入父分类", "导入餐饮", TransactionType.EXPENSE)).isNotNull();

        String batch = UUID.randomUUID().toString();
        String header = "ID,交易日期,类型,金额,描述,原始文本,创建人,分类,父分类\n";
        String first = header
                + ",2026-11-20,EXPENSE,20,午餐,午餐," + USERNAME + ",导入餐饮,导入父分类\n"
                + ",2026-11-20,EXPENSE,bad,晚餐,晚餐," + USERNAME + ",导入餐饮,导入父分类\n";
        importCsv(batch, first)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.createdCount").value(1))
                .andExpect(jsonPath("$.data.errorCount").value(1))
                .andExpect(jsonPath("$.data.skippedCount").value(0));

        String fixed = first.replace(",bad,", ",30,");
        importCsv(batch, fixed)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.createdCount").value(1))
                .andExpect(jsonPath("$.data.errorCount").value(0))
                .andExpect(jsonPath("$.data.skippedCount").value(1));

        // 已成功的行内容变化 → 拒绝整批，避免重复入账
        importCsv(batch, fixed.replace(",20,", ",25,"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IMPORT_CONFLICT"));
    }

    @Test
    void statisticsSupportCustomRangesAndRejectInvalidOnes() throws Exception {
        Account statsAccount = account("统计范围账户");
        seededDatedTransaction("范围内", TransactionType.EXPENSE, "20.00",
                statsAccount.getId(), LocalDate.of(2024, 2, 29), expenseCategory);
        seededDatedTransaction("范围外", TransactionType.EXPENSE, "30.00",
                statsAccount.getId(), LocalDate.of(2024, 3, 2), expenseCategory);

        mockMvc.perform(get("/api/statistics/summary").header("X-Ledger-Id", ledgerId)
                        .param("period", "custom")
                        .param("startDate", "2024-02-29")
                        .param("endDate", "2024-03-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalExpense").value(20.0))
                .andExpect(jsonPath("$.data.periodStart").value("2024-02-29"))
                .andExpect(jsonPath("$.data.periodEnd").value("2024-03-01"))
                .andExpect(jsonPath("$.data.previousStart").value("2024-02-27"))
                .andExpect(jsonPath("$.data.previousEnd").value("2024-02-28"));

        for (String path : java.util.List.of("by-category", "trend", "trend/daily", "top-expenses")) {
            mockMvc.perform(get("/api/statistics/" + path).header("X-Ledger-Id", ledgerId)
                            .param("period", "custom")
                            .param("startDate", "2024-02-29")
                            .param("endDate", "2024-03-01"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data").isArray());
        }

        for (String query : java.util.List.of(
                "period=custom",
                "period=custom&startDate=2024-01-01&endDate=2025-01-01",
                "period=custom&startDate=2024-03-01&endDate=2024-02-29")) {
            mockMvc.perform(get("/api/statistics/summary?" + query).header("X-Ledger-Id", ledgerId))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.success").value(false));
        }
    }

    private org.springframework.test.web.servlet.ResultActions importCsv(String batchId, String content)
            throws Exception {
        return mockMvc.perform(multipart("/api/transactions/import")
                .file(new MockMultipartFile("file", "transactions.csv", "text/csv",
                        content.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .param("batchId", batchId)
                .header("X-Ledger-Id", ledgerId)
                .with(csrf()));
    }

    private Transaction seededDatedTransaction(String description, TransactionType type, String amount,
                                               Long accountId, LocalDate date, Category category) {
        Transaction tx = new Transaction();
        tx.setLedgerId(ledgerId);
        tx.setCreatedBy(USERNAME);
        tx.setAmount(new BigDecimal(amount));
        tx.setType(type);
        tx.setDescription(description);
        tx.setOriginalText(description);
        tx.setTransactionDate(date);
        tx.setCategoryEntity(category);
        tx.setAccountId(accountId);
        return transactionRepository.saveAndFlush(tx);
    }

    private Account account(String name) {
        Account account = new Account();
        account.setName(name);
        account.setType(AccountType.VIRTUAL);
        account.setInitialBalance(BigDecimal.ZERO);
        account.setLedgerId(ledgerId);
        account.setCreatedBy(USERNAME);
        return accountRepository.save(account);
    }

    private Transaction seededTransaction(String description, String merchant, String amount, Long accountId) {
        Transaction tx = new Transaction();
        tx.setLedgerId(ledgerId);
        tx.setCreatedBy(USERNAME);
        tx.setAmount(new BigDecimal(amount));
        tx.setType(TransactionType.EXPENSE);
        tx.setDescription(description);
        tx.setOriginalText(description);
        tx.setParsedMerchant(merchant);
        tx.setTransactionDate(LocalDate.of(2026, 8, 10));
        tx.setCategoryEntity(expenseCategory);
        tx.setAccountId(accountId);
        return transactionRepository.saveAndFlush(tx);
    }

    private Category category(String name, TransactionType type) {
        Category category = new Category();
        category.setName(name);
        category.setLevel(1);
        category.setType(type);
        return categoryRepository.save(category);
    }

    private String saveRequest(TransactionType type, Long categoryId) throws Exception {
        Map<String, Object> request = Map.of(
                "amount", "35.00",
                "type", type.name(),
                "description", "接口测试交易",
                "originalText", "接口测试交易",
                "categoryId", categoryId,
                "transactionDate", "2026-07-10"
        );
        return objectMapper.writeValueAsString(request);
    }
}
