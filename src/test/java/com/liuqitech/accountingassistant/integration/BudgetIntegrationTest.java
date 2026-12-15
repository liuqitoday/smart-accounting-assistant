package com.liuqitech.accountingassistant.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.liuqitech.accountingassistant.dto.BudgetCategoryProgressDto;
import com.liuqitech.accountingassistant.dto.MonthlyBudgetDto;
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
import com.liuqitech.accountingassistant.service.BudgetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:budgetdb;DB_CLOSE_DELAY=-1",
        "spring.sql.init.mode=never"
})
class BudgetIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private BudgetService budgetService;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private LedgerRepository ledgerRepository;
    @Autowired private LedgerMemberRepository ledgerMemberRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private UserRepository userRepository;

    private Long ledgerId;
    private Long otherLedgerId;
    private Category food;
    private Category childFood;
    private Category shopping;
    private Category income;
    private Category transfer;

    @BeforeEach
    void setUp() {
        ensureUser("writer");
        ensureUser("viewer");
        ensureUser("outsider");

        Ledger ledger = ledgerRepository.save(new Ledger("预算测试账本", "writer"));
        ledgerId = ledger.getId();
        ledgerMemberRepository.save(new LedgerMember(ledgerId, "writer", LedgerRole.OWNER));
        ledgerMemberRepository.save(new LedgerMember(ledgerId, "viewer", LedgerRole.VIEWER));

        Ledger other = ledgerRepository.save(new Ledger("预算其他账本", "outsider"));
        otherLedgerId = other.getId();
        ledgerMemberRepository.save(new LedgerMember(otherLedgerId, "outsider", LedgerRole.OWNER));

        food = category("预算餐饮" + ledgerId, null, TransactionType.EXPENSE);
        childFood = category("预算中餐" + ledgerId, food, TransactionType.EXPENSE);
        shopping = category("预算购物" + ledgerId, null, TransactionType.EXPENSE);
        income = category("预算收入" + ledgerId, null, TransactionType.INCOME);
        transfer = category("预算转账" + ledgerId, null, TransactionType.TRANSFER);
    }

    @Test
    void monthlyBudgetTracksActualPendingAndCategoryProgress() throws Exception {
        putBudget("writer", ledgerId, budgetBody("2024-02", 0L, "100.01",
                List.of(Map.of("categoryId", food.getId(), "amount", "80.00"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1));

        transaction(ledgerId, "80.00", LocalDate.of(2024, 2, 1), TransactionType.EXPENSE, childFood, null);
        transaction(ledgerId, "0.01", LocalDate.of(2024, 2, 15), TransactionType.EXPENSE, shopping, null);
        transaction(ledgerId, "24.00", LocalDate.of(2024, 2, 29), TransactionType.EXPENSE, childFood, null);
        transaction(ledgerId, "0.30", LocalDate.of(2024, 2, 2), TransactionType.INCOME, income, null);
        transaction(ledgerId, "0.40", LocalDate.of(2024, 2, 2), TransactionType.TRANSFER, transfer, null);
        transaction(ledgerId, "0.50", LocalDate.of(2024, 2, 2), TransactionType.EXPENSE, childFood, LocalDateTime.now());
        transaction(ledgerId, "0.60", LocalDate.of(2024, 1, 31), TransactionType.EXPENSE, childFood, null);
        transaction(ledgerId, "0.70", LocalDate.of(2024, 3, 1), TransactionType.EXPENSE, childFood, null);
        transaction(otherLedgerId, "0.80", LocalDate.of(2024, 2, 2), TransactionType.EXPENSE, childFood, null);

        MonthlyBudgetDto result = budgetService.getMonthlyBudget(
                ledgerId, "", LocalDate.of(2024, 2, 15));
        assertThat(result.getMonth()).isEqualTo("2024-02");
        assertThat(result.getPreviousMonth()).isEqualTo("2024-01");
        assertThat(result.getToday()).isEqualTo("2024-02-15");
        assertThat(result.getEndDate()).isEqualTo("2024-02-29");
        assertThat(result.getDaysLeft()).isEqualTo(15);
        assertThat(result.getVersion()).isEqualTo(1);
        assertThat(result.isHasPrevious()).isFalse();
        assertThat(result.getTotal().getAmount()).isEqualTo("100.01");
        assertThat(result.getTotal().getSpent()).isEqualTo("80.01");
        assertThat(result.getTotal().getPending()).isEqualTo("24.00");
        assertThat(result.getTotal().getRemaining()).isEqualTo("20.00");
        assertThat(result.getTotal().getDaily()).isEqualTo("1.33");
        assertThat(result.getTotal().getPercent()).isEqualTo(80);
        assertThat(result.getCategories()).hasSize(1);
        BudgetCategoryProgressDto category = result.getCategories().get(0);
        assertThat(category.getCategoryId()).isEqualTo(food.getId());
        assertThat(category.getName()).isEqualTo(food.getName());
        assertThat(category.getAmount()).isEqualTo("80.00");
        assertThat(category.getSpent()).isEqualTo("80.00");
        assertThat(category.getPending()).isEqualTo("24.00");
        assertThat(category.getRemaining()).isEqualTo("0.00");
        assertThat(category.getDaily()).isEqualTo("0.00");
        assertThat(category.getPercent()).isEqualTo(100);

        // 过去月份按真实今天计算：未到期交易也计入已发生，且不再计算日均可用
        mockMvc.perform(get("/api/budgets").param("month", "2024-02")
                        .with(user("viewer")).header("X-Ledger-Id", ledgerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.daysLeft").value(0))
                .andExpect(jsonPath("$.data.total.remaining").value("-4.00"))
                .andExpect(jsonPath("$.data.total.daily").value("0.00"))
                .andExpect(jsonPath("$.data.categories[0].spent").value("104.00"))
                .andExpect(jsonPath("$.data.categories[0].remaining").value("-24.00"));

        // 其他账本隔离：没有预算时返回空预算
        mockMvc.perform(get("/api/budgets").param("month", "2024-02")
                        .with(user("outsider")).header("X-Ledger-Id", otherLedgerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").doesNotExist())
                .andExpect(jsonPath("$.data.categories.length()").value(0))
                .andExpect(jsonPath("$.data.version").value(0));
        mockMvc.perform(get("/api/budgets").param("month", "2024-02")
                        .with(user("outsider")).header("X-Ledger-Id", ledgerId))
                .andExpect(status().isForbidden());

        // 下个月可沿用上月预算
        mockMvc.perform(get("/api/budgets").param("month", "2024-03")
                        .with(user("writer")).header("X-Ledger-Id", ledgerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasPrevious").value(true))
                .andExpect(jsonPath("$.data.total").doesNotExist());
    }

    @Test
    void budgetValidationAndConcurrentEditors() throws Exception {
        ledgerMemberRepository.save(new LedgerMember(ledgerId, "outsider", LedgerRole.EDITOR));

        Map<String, Object> input = budgetBody("2030-01", 0L, "20.00", List.of());
        putBudget("viewer", ledgerId, input).andExpect(status().isForbidden());
        putBudget("outsider", ledgerId, input)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1));
        putBudget("writer", ledgerId, input)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("VERSION_CONFLICT"));

        input.put("expectedVersion", 1L);
        for (String amount : List.of("-1", "0", "0.001", "1e3", "10000000000000")) {
            input.put("total", amount);
            putBudget("writer", ledgerId, input)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("月预算须大于 0，最多两位小数"));
        }

        input.put("total", "19.99");
        for (Long categoryId : List.of(income.getId(), childFood.getId(), 999999L)) {
            input.put("categories", List.of(Map.of("categoryId", categoryId, "amount", "1.00")));
            putBudget("writer", ledgerId, input)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("请选择一级支出分类"));
        }
        Map<String, Object> eight = new HashMap<>();
        eight.put("categoryId", food.getId());
        eight.put("amount", "8.00");
        input.put("categories", List.of(eight, new HashMap<>(eight)));
        putBudget("writer", ledgerId, input)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("同一分类只能设置一次预算"));
        input.put("categories", List.of(eight,
                Map.of("categoryId", shopping.getId(), "amount", "12.00")));
        putBudget("writer", ledgerId, input)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("各分类的预算合计不能超过月预算"));
        assertThat(categoryBudgetCount()).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT version FROM monthly_budgets WHERE ledger_id = ? AND budget_month = ?",
                Long.class, ledgerId, "2030-01")).isEqualTo(1L);

        input.put("categories", List.of(eight));
        putBudget("writer", ledgerId, input)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2));

        putBudget("writer", ledgerId, clearBody("2030-01", 2L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(3));
        assertThat(categoryBudgetCount()).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT amount FROM monthly_budgets WHERE ledger_id = ? AND budget_month = ?",
                BigDecimal.class, ledgerId, "2030-01")).isNull();

        input.put("expectedVersion", 0L);
        putBudget("writer", ledgerId, input)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("VERSION_CONFLICT"));

        putBudget("writer", ledgerId, clearBody("2030-01", 0L))
                .andExpect(status().isBadRequest());
        Map<String, Object> badClear = clearBody("2030-01", 3L);
        badClear.put("total", "10.00");
        putBudget("writer", ledgerId, badClear).andExpect(status().isBadRequest());
        Map<String, Object> missingVersion = budgetBody("2030-01", null, "10.00", List.of());
        putBudget("writer", ledgerId, missingVersion).andExpect(status().isBadRequest());
        putBudget("writer", ledgerId, budgetBody("2030-13", 3L, "10.00", List.of()))
                .andExpect(status().isBadRequest());
    }

    private Map<String, Object> budgetBody(String month, Long expectedVersion, String total,
                                           List<Map<String, Object>> categories) {
        Map<String, Object> body = new HashMap<>();
        body.put("month", month);
        body.put("expectedVersion", expectedVersion);
        body.put("total", total);
        body.put("categories", categories);
        return body;
    }

    private Map<String, Object> clearBody(String month, Long expectedVersion) {
        Map<String, Object> body = new HashMap<>();
        body.put("month", month);
        body.put("expectedVersion", expectedVersion);
        body.put("clear", true);
        return body;
    }

    private ResultActions putBudget(String username, Long ledger, Map<String, Object> body) throws Exception {
        return mockMvc.perform(put("/api/budgets")
                .with(user(username))
                .with(csrf())
                .header("X-Ledger-Id", ledger)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private void ensureUser(String username) {
        userRepository.findByUsername(username).orElseGet(() -> {
            User user = new User();
            user.setUsername(username);
            user.setPassword("unused-test-password");
            return userRepository.save(user);
        });
    }

    private Category category(String name, Category parent, TransactionType type) {
        Category category = new Category();
        category.setName(name);
        category.setParent(parent);
        category.setLevel(parent == null ? 1 : 2);
        category.setType(type);
        return categoryRepository.saveAndFlush(category);
    }

    private void transaction(Long ledger, String amount, LocalDate date, TransactionType type,
                             Category category, LocalDateTime deletedAt) {
        Transaction transaction = new Transaction();
        transaction.setLedgerId(ledger);
        transaction.setCreatedBy("writer");
        transaction.setAmount(new BigDecimal(amount));
        transaction.setType(type);
        transaction.setDescription("预算测试");
        transaction.setOriginalText("预算测试");
        transaction.setTransactionDate(date);
        transaction.setCategoryEntity(category);
        transaction.setDeletedAt(deletedAt);
        transactionRepository.saveAndFlush(transaction);
    }

    private int categoryBudgetCount() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM category_budgets WHERE ledger_id = ?",
                Integer.class, ledgerId);
    }
}
