package com.liuqitech.accountingassistant.integration;

import com.liuqitech.accountingassistant.dto.CreateRecurringBillRequest;
import com.liuqitech.accountingassistant.dto.GenerateRecurringBillsResult;
import com.liuqitech.accountingassistant.dto.RecurringBillDto;
import com.liuqitech.accountingassistant.dto.UpdateRecurringBillRequest;
import com.liuqitech.accountingassistant.entity.Account;
import com.liuqitech.accountingassistant.entity.Category;
import com.liuqitech.accountingassistant.entity.Ledger;
import com.liuqitech.accountingassistant.entity.LedgerMember;
import com.liuqitech.accountingassistant.entity.Transaction;
import com.liuqitech.accountingassistant.enums.AccountType;
import com.liuqitech.accountingassistant.enums.LedgerRole;
import com.liuqitech.accountingassistant.enums.RecurringFrequency;
import com.liuqitech.accountingassistant.enums.TransactionType;
import com.liuqitech.accountingassistant.repository.AccountRepository;
import com.liuqitech.accountingassistant.repository.CategoryRepository;
import com.liuqitech.accountingassistant.repository.LedgerMemberRepository;
import com.liuqitech.accountingassistant.repository.LedgerRepository;
import com.liuqitech.accountingassistant.repository.TransactionRepository;
import com.liuqitech.accountingassistant.service.CategoryService;
import com.liuqitech.accountingassistant.service.RecurringBillService;
import com.liuqitech.accountingassistant.util.AppClock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * 逐规则事务隔离的真实提交边界验证：不加类级 @Transactional，
 * generateDueForLedger 会真正提交，暴露"单坏规则回滚整批"缺陷。
 */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.ai.openai.api-key=test-key",
        "spring.datasource.url=jdbc:h2:mem:recurringisolationdb",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.mode=never"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class RecurringGenerationIsolationTest {

    static final String USERNAME = "isolation_user";

    @Autowired RecurringBillService recurringBillService;
    @Autowired CategoryService categoryService;
    @Autowired CategoryRepository categoryRepository;
    @Autowired AccountRepository accountRepository;
    @Autowired LedgerRepository ledgerRepository;
    @Autowired LedgerMemberRepository ledgerMemberRepository;
    @Autowired TransactionRepository transactionRepository;

    @Test
    void brokenRuleDoesNotRollBackHealthyRuleAcrossCommit() {
        Ledger ledger = ledgerRepository.save(new Ledger("隔离测试账本", USERNAME));
        Long ledgerId = ledger.getId();
        ledgerMemberRepository.save(new LedgerMember(ledgerId, USERNAME, LedgerRole.OWNER));
        category(CategoryService.TRANSFER_CATEGORY_NAME, TransactionType.TRANSFER);
        Category incomeCategory = category("测试收入", TransactionType.INCOME);

        Long accountA = account(ledgerId, "工资卡").getId();
        Long accountB = account(ledgerId, "房贷账户").getId();

        // 坏规则：转账 A→B，随后删除转入账户 B，今天到期
        RecurringBillDto broken = recurringBillService.create(ledgerId, USERNAME,
                dueTransferRequest(accountA, accountB));
        accountRepository.deleteById(accountB);

        // 健康规则：收入，今天到期
        RecurringBillDto healthy = recurringBillService.create(ledgerId, USERNAME,
                dueIncomeRequest(accountA, incomeCategory.getId()));

        // 真实提交边界：不应抛异常给调用方（含 commit 期 UnexpectedRollbackException）
        GenerateRecurringBillsResult[] holder = new GenerateRecurringBillsResult[1];
        assertThatCode(() -> holder[0] = recurringBillService.generateDueForLedger(ledgerId))
                .doesNotThrowAnyException();
        GenerateRecurringBillsResult result = holder[0];
        assertThat(result.getGeneratedCount()).isEqualTo(1);
        assertThat(result.getFailedRuleIds()).containsExactly(broken.getId());

        // 健康规则的交易在提交后仍存在，坏规则未产生任何行
        List<Transaction> all = transactionRepository.findAll();
        assertThat(all).hasSize(1);
        assertThat(all.get(0).getRecurringBillId()).isEqualTo(healthy.getId());
        assertThat(transactionRepository.count()).isEqualTo(1);
        assertThat(broken.getId()).isNotNull();
    }

    @Test
    void editingContentPreservesOutstandingNextRunDateAndCatchesUp() {
        Ledger ledger = ledgerRepository.save(new Ledger("补记测试账本", USERNAME));
        Long ledgerId = ledger.getId();
        ledgerMemberRepository.save(new LedgerMember(ledgerId, USERNAME, LedgerRole.OWNER));
        Category incomeCategory = category("补记收入", TransactionType.INCOME);
        Long accountId = account(ledgerId, "补记卡").getId();

        LocalDate start = AppClock.today().minusMonths(2).withDayOfMonth(1);
        RecurringBillDto created = recurringBillService.create(ledgerId, USERNAME,
                incomeRequest("补记规则", start, 31, accountId, incomeCategory.getId()));
        assertThat(created.getNextRunDate()).isBeforeOrEqualTo(AppClock.today());

        UpdateRecurringBillRequest update = new UpdateRecurringBillRequest();
        update.setName("补记规则");
        update.setAmount(new BigDecimal("100.00"));
        update.setType(TransactionType.INCOME);
        update.setDescription("补记收入");
        update.setFrequency(RecurringFrequency.MONTHLY);
        update.setDayOfMonth(31);
        update.setStartDate(start);
        update.setCategoryId(incomeCategory.getId());
        update.setAccountId(accountId);
        update.setNote("新备注");
        RecurringBillDto updated = recurringBillService.update(ledgerId, created.getId(), update);

        // 只改备注不应跳过此前尚未生成的期次
        assertThat(updated.getNextRunDate()).isEqualTo(created.getNextRunDate());

        GenerateRecurringBillsResult catchUp = recurringBillService.generateDueForBill(ledgerId, created.getId());
        assertThat(catchUp.getGeneratedCount()).isGreaterThanOrEqualTo(2);
        assertThat(recurringBillService.generateDueForBill(ledgerId, created.getId()).getGeneratedCount()).isZero();
        assertThat(transactionRepository.findAll())
                .allSatisfy(tx -> assertThat(tx.getTransactionDate()).isBeforeOrEqualTo(AppClock.today()))
                .allSatisfy(tx -> assertThat(tx.getNote()).isEqualTo("新备注"));
    }

    private CreateRecurringBillRequest incomeRequest(String name, LocalDate start, int dayOfMonth,
                                                     Long accountId, Long categoryId) {
        CreateRecurringBillRequest req = new CreateRecurringBillRequest();
        req.setName(name);
        req.setAmount(new BigDecimal("100.00"));
        req.setType(TransactionType.INCOME);
        req.setDescription("补记收入");
        req.setFrequency(RecurringFrequency.MONTHLY);
        req.setDayOfMonth(dayOfMonth);
        req.setStartDate(start);
        req.setCategoryId(categoryId);
        req.setAccountId(accountId);
        return req;
    }

    private CreateRecurringBillRequest dueTransferRequest(Long from, Long to) {
        CreateRecurringBillRequest req = new CreateRecurringBillRequest();
        req.setName("每月还房贷");
        req.setAmount(new BigDecimal("5000.00"));
        req.setType(TransactionType.TRANSFER);
        req.setDescription("房贷还款");
        req.setFrequency(RecurringFrequency.MONTHLY);
        req.setDayOfMonth(AppClock.today().getDayOfMonth());
        req.setStartDate(AppClock.today());
        req.setAccountId(from);
        req.setCounterAccountId(to);
        return req;
    }

    private CreateRecurringBillRequest dueIncomeRequest(Long accountId, Long categoryId) {
        CreateRecurringBillRequest req = new CreateRecurringBillRequest();
        req.setName("每月工资");
        req.setAmount(new BigDecimal("5000.00"));
        req.setType(TransactionType.INCOME);
        req.setDescription("工资");
        req.setFrequency(RecurringFrequency.MONTHLY);
        req.setDayOfMonth(AppClock.today().getDayOfMonth());
        req.setStartDate(AppClock.today());
        req.setCategoryId(categoryId);
        req.setAccountId(accountId);
        return req;
    }

    private Category category(String name, TransactionType type) {
        Category category = new Category();
        category.setName(name);
        category.setLevel(1);
        category.setType(type);
        return categoryRepository.save(category);
    }

    private Account account(Long ledgerId, String name) {
        Account account = new Account();
        account.setName(name);
        account.setType(AccountType.DEBIT_CARD);
        account.setInitialBalance(new BigDecimal("0"));
        account.setLedgerId(ledgerId);
        account.setCreatedBy(USERNAME);
        return accountRepository.save(account);
    }
}
