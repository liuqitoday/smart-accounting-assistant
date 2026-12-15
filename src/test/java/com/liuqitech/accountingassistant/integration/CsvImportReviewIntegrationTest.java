package com.liuqitech.accountingassistant.integration;

import com.liuqitech.accountingassistant.entity.Category;
import com.liuqitech.accountingassistant.entity.Ledger;
import com.liuqitech.accountingassistant.entity.LedgerMember;
import com.liuqitech.accountingassistant.entity.Transaction;
import com.liuqitech.accountingassistant.entity.User;
import com.liuqitech.accountingassistant.enums.LedgerRole;
import com.liuqitech.accountingassistant.enums.TransactionType;
import com.liuqitech.accountingassistant.repository.CategoryRepository;
import com.liuqitech.accountingassistant.repository.LedgerMemberRepository;
import com.liuqitech.accountingassistant.repository.LedgerRepository;
import com.liuqitech.accountingassistant.repository.TransactionRepository;
import com.liuqitech.accountingassistant.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:csvreviewdb;DB_CLOSE_DELAY=-1",
        "spring.sql.init.mode=never"
})
@WithMockUser(username = CsvImportReviewIntegrationTest.USERNAME)
class CsvImportReviewIntegrationTest {

    static final String USERNAME = "csv_review_user";
    private static final String HEADER =
            "ID,交易日期,类型,金额,描述,原始文本,创建人,分类,父分类,标签\n";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private LedgerRepository ledgerRepository;
    @Autowired private LedgerMemberRepository ledgerMemberRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private UserRepository userRepository;

    private Long ledgerId;
    private Category category;
    private String categoryName;
    private String parentName;

    @BeforeEach
    void setUp() {
        Ledger ledger = ledgerRepository.save(new Ledger("CSV核对账本", USERNAME));
        ledgerId = ledger.getId();
        ledgerMemberRepository.save(new LedgerMember(ledgerId, USERNAME, LedgerRole.OWNER));
        userRepository.findByUsername(USERNAME).orElseGet(() -> {
            User user = new User();
            user.setUsername(USERNAME);
            user.setPassword("unused-test-password");
            user.setDefaultLedgerId(ledgerId);
            return userRepository.save(user);
        });
        Category parent = new Category();
        parent.setName("核对父分类" + ledgerId);
        parent.setLevel(1);
        parent.setType(TransactionType.EXPENSE);
        parent = categoryRepository.saveAndFlush(parent);
        category = new Category();
        category.setName("核对餐饮" + ledgerId);
        category.setLevel(2);
        category.setType(TransactionType.EXPENSE);
        category.setParent(parent);
        categoryName = category.getName();
        parentName = parent.getName();
        categoryRepository.saveAndFlush(category);
    }

    @Test
    void csvPreviewConfirmUndoProtectsPreviewAndRejectsConcurrentEdits() throws Exception {
        String batchId = UUID.randomUUID().toString();
        String content = HEADER
                + ",2026-11-20,EXPENSE,20,午餐,午餐," + USERNAME + "," + categoryName + "," + parentName + ",工作餐\n"
                + ",2026-11-20,EXPENSE,20.00,午餐,午餐," + USERNAME + "," + categoryName + "," + parentName + ",工作餐\n"
                + ",2026-11-20,EXPENSE,12.30,晚餐,晚餐," + USERNAME + "," + categoryName + "," + parentName + ",工作餐\n"
                + ",2026-11-20,EXPENSE,错误,晚餐,晚餐," + USERNAME + "," + categoryName + "," + parentName + ",错误标签\n";

        uploadCsv("/preview", content, Map.of()).andExpect(status().isBadRequest());

        String previewBody = uploadCsv("/preview", content, Map.of("batchId", batchId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalRows").value(4))
                .andExpect(jsonPath("$.data.createdCount").value(2))
                .andExpect(jsonPath("$.data.duplicateCount").value(1))
                .andExpect(jsonPath("$.data.skippedCount").value(1))
                .andExpect(jsonPath("$.data.errorCount").value(1))
                .andExpect(jsonPath("$.data.duplicates[0].row").value(3))
                .andExpect(jsonPath("$.data.duplicates[0].sourceRow").value(2))
                .andExpect(jsonPath("$.data.undoId").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String previewToken = com.jayway.jsonpath.JsonPath.read(previewBody, "$.data.previewToken");
        org.assertj.core.api.Assertions.assertThat(previewToken).isNotBlank();
        assertThatLedgerCounts(0, 0, 0, 0);

        // 改动查重策略或文件后，旧预览令牌必须失效且不落任何数据
        uploadCsv("/confirm", content, Map.of("batchId", batchId, "previewToken", previewToken,
                "duplicatePolicy", "allow"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IMPORT_CONFLICT"));
        uploadCsv("/confirm", content.replace("晚餐", "早餐"), Map.of("batchId", batchId,
                "previewToken", previewToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IMPORT_CONFLICT"));
        assertThatLedgerCounts(0, 0, 0, 0);

        String confirmedBody = uploadCsv("/confirm", content, Map.of("batchId", batchId,
                "previewToken", previewToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.createdCount").value(2))
                .andExpect(jsonPath("$.data.duplicateCount").value(1))
                .andExpect(jsonPath("$.data.errorCount").value(1))
                .andReturn().getResponse().getContentAsString();
        String undoId = com.jayway.jsonpath.JsonPath.read(confirmedBody, "$.data.undoId");
        org.assertj.core.api.Assertions.assertThat(undoId).isNotBlank();
        assertThatLedgerCounts(2, 0, 1, 3);

        // 确认响应丢失后重试同一确认：重放原回执（同一 undoId）且不重复写入
        uploadCsv("/confirm", content, Map.of("batchId", batchId, "previewToken", previewToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.undoId").value(undoId))
                .andExpect(jsonPath("$.data.createdCount").value(2))
                .andExpect(jsonPath("$.data.receiptId").value(previewToken));
        assertThatLedgerCounts(2, 0, 1, 3);
        uploadCsv("/confirm", content.replace("晚餐", "早餐"), Map.of("batchId", batchId,
                "previewToken", previewToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IMPORT_CONFLICT"))
                .andExpect(jsonPath("$.message").value("确认内容与原批次不符，请重新预览。"));

        // 只读成员不能撤销，且只能看到自己的导入记录
        String viewer = "csv_viewer_" + ledgerId;
        User viewerUser = new User();
        viewerUser.setUsername(viewer);
        viewerUser.setPassword("unused-test-password");
        viewerUser.setDefaultLedgerId(ledgerId);
        userRepository.save(viewerUser);
        ledgerMemberRepository.save(new LedgerMember(ledgerId, viewer, LedgerRole.VIEWER));
        mockMvc.perform(get("/api/transactions/import/history")
                        .with(user(USERNAME))
                        .header("X-Ledger-Id", ledgerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].receiptId").value(previewToken))
                .andExpect(jsonPath("$.data[0].undoId").value(undoId))
                .andExpect(jsonPath("$.data[0].importedAt").isNotEmpty())
                .andExpect(jsonPath("$.data[0].createdCount").value(2))
                .andExpect(jsonPath("$.data[0].duplicateCount").value(1))
                .andExpect(jsonPath("$.data[0].errorCount").value(1))
                .andExpect(jsonPath("$.data[0].duplicates").doesNotExist())
                .andExpect(jsonPath("$.data[0].errors").doesNotExist());
        mockMvc.perform(get("/api/transactions/import/history")
                        .with(user(viewer))
                        .header("X-Ledger-Id", ledgerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        undo(ledgerId, undoId, viewer).andExpect(status().isForbidden());

        // 其他账本找不到撤销记录
        Ledger other = ledgerRepository.save(new Ledger("CSV其他账本", USERNAME));
        ledgerMemberRepository.save(new LedgerMember(other.getId(), USERNAME, LedgerRole.OWNER));
        undo(other.getId(), undoId, USERNAME).andExpect(status().isNotFound());

        // 只要新增交易被修改，整批拒绝撤销，不产生部分撤销
        Long newest = jdbc.queryForObject(
                "SELECT MAX(id) FROM transactions WHERE ledger_id = ? AND deleted_at IS NULL",
                Long.class, ledgerId);
        jdbc.update("UPDATE transactions SET note = ?, version = version + 1 WHERE id = ?", "已修改", newest);
        undo(ledgerId, undoId, USERNAME)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IMPORT_CONFLICT"));
        assertThatLedgerCounts(2, 0, 1, 3);
    }

    @Test
    void csvProtectsPreviewedEditsAndUndoOnlyRemovesNewRows() throws Exception {
        Transaction existing = new Transaction();
        existing.setLedgerId(ledgerId);
        existing.setCreatedBy(USERNAME);
        existing.setAmount(new BigDecimal("99.00"));
        existing.setType(TransactionType.EXPENSE);
        existing.setDescription("午餐");
        existing.setOriginalText("午餐");
        existing.setTransactionDate(LocalDate.of(2026, 11, 20));
        existing.setCategoryEntity(category);
        existing = transactionRepository.saveAndFlush(existing);

        String batchId = UUID.randomUUID().toString();
        String content = HEADER
                + existing.getId() + ",2026-11-20,EXPENSE,25,午餐,午餐," + USERNAME + "," + categoryName + "," + parentName + ",\n"
                + ",2026-11-20,EXPENSE,52,晚餐,晚餐," + USERNAME + "," + categoryName + "," + parentName + ",\n";
        String previewBody = uploadCsv("/preview", content, Map.of("batchId", batchId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.updatedCount").value(1))
                .andExpect(jsonPath("$.data.createdCount").value(1))
                .andReturn().getResponse().getContentAsString();
        String staleToken = com.jayway.jsonpath.JsonPath.read(previewBody, "$.data.previewToken");

        jdbc.update("UPDATE transactions SET amount = 89.00, version = version + 1 WHERE id = ?", existing.getId());
        uploadCsv("/confirm", content, Map.of("batchId", batchId, "previewToken", staleToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IMPORT_CONFLICT"));
        org.assertj.core.api.Assertions.assertThat(activeTransactionCount()).isEqualTo(1);

        previewBody = uploadCsv("/preview", content, Map.of("batchId", batchId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String freshToken = com.jayway.jsonpath.JsonPath.read(previewBody, "$.data.previewToken");
        String confirmedBody = uploadCsv("/confirm", content, Map.of("batchId", batchId, "previewToken", freshToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.updatedCount").value(1))
                .andExpect(jsonPath("$.data.createdCount").value(1))
                .andReturn().getResponse().getContentAsString();
        String undoId = com.jayway.jsonpath.JsonPath.read(confirmedBody, "$.data.undoId");
        org.assertj.core.api.Assertions.assertThat(activeTransactionCount()).isEqualTo(2);

        undo(ledgerId, undoId, USERNAME)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.undoneCount").value(1));
        undo(ledgerId, undoId, USERNAME)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.undoneCount").value(0));

        // 已撤销的确认重放时不再提供撤销入口
        uploadCsv("/confirm", content, Map.of("batchId", batchId, "previewToken", freshToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.undone").value(true))
                .andExpect(jsonPath("$.data.undoId").doesNotExist());
        mockMvc.perform(get("/api/transactions/import/history")
                        .with(user(USERNAME))
                        .header("X-Ledger-Id", ledgerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].undone").value(true))
                .andExpect(jsonPath("$.data[0].undoId").doesNotExist());

        org.assertj.core.api.Assertions.assertThat(activeTransactionCount()).isEqualTo(1);
        BigDecimal sum = jdbc.queryForObject(
                "SELECT SUM(amount) FROM transactions WHERE ledger_id = ? AND deleted_at IS NULL",
                BigDecimal.class, ledgerId);
        org.assertj.core.api.Assertions.assertThat(sum).isEqualByComparingTo("25.00");
        Integer allRows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM transactions WHERE ledger_id = ?", Integer.class, ledgerId);
        org.assertj.core.api.Assertions.assertThat(allRows).isEqualTo(2);
    }

    @Test
    void csvSkipsCrossBatchDuplicatesUnlessExplicitlyAllowed() throws Exception {
        String content = HEADER
                + ",2026-11-20,EXPENSE,20,午餐,午餐," + USERNAME + "," + categoryName + "," + parentName + ",\n";
        uploadCsv("", content, Map.of("batchId", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.createdCount").value(1));

        String batchId = UUID.randomUUID().toString();
        uploadCsv("", content, Map.of("batchId", batchId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.createdCount").value(0))
                .andExpect(jsonPath("$.data.duplicateCount").value(1))
                .andExpect(jsonPath("$.data.skippedCount").value(1));

        uploadCsv("", content, Map.of("batchId", batchId, "duplicatePolicy", "allow"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.createdCount").value(1))
                .andExpect(jsonPath("$.data.duplicateCount").value(0));
        org.assertj.core.api.Assertions.assertThat(activeTransactionCount()).isEqualTo(2);
    }

    private org.springframework.test.web.servlet.ResultActions uploadCsv(String action, String content,
                                                                          Map<String, String> fields) throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "transactions.csv", "text/csv", content.getBytes(StandardCharsets.UTF_8));
        MockMultipartHttpServletRequestBuilder builder =
                multipart("/api/transactions/import" + action);
        builder.file(file)
                .header("X-Ledger-Id", ledgerId)
                .with(csrf());
        fields.forEach(builder::param);
        return mockMvc.perform(builder);
    }

    private org.springframework.test.web.servlet.ResultActions undo(Long targetLedger, String undoId,
                                                                    String username) throws Exception {
        return mockMvc.perform(post("/api/transactions/import/undo")
                .with(csrf())
                .with(user(username))
                .header("X-Ledger-Id", targetLedger)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"undoId\":\"" + undoId + "\"}"));
    }

    private void assertThatLedgerCounts(int activeTransactions, int accounts, int tags, int receipts) {
        org.assertj.core.api.Assertions.assertThat(activeTransactionCount()).isEqualTo(activeTransactions);
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM accounts WHERE ledger_id = ?", Integer.class, ledgerId))
                .isEqualTo(accounts);
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM tags WHERE ledger_id = ?", Integer.class, ledgerId))
                .isEqualTo(tags);
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM transaction_save_receipts WHERE ledger_id = ?", Integer.class, ledgerId))
                .isEqualTo(receipts);
    }

    private int activeTransactionCount() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM transactions WHERE ledger_id = ? AND deleted_at IS NULL",
                Integer.class, ledgerId);
    }
}
