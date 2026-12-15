package com.liuqitech.accountingassistant.service;

import com.liuqitech.accountingassistant.dto.BudgetCategoryProgressDto;
import com.liuqitech.accountingassistant.dto.BudgetProgressDto;
import com.liuqitech.accountingassistant.dto.BudgetSaveResult;
import com.liuqitech.accountingassistant.dto.BudgetUpdateRequest;
import com.liuqitech.accountingassistant.dto.MonthlyBudgetDto;
import com.liuqitech.accountingassistant.exception.BusinessException;
import com.liuqitech.accountingassistant.util.AppClock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 月度预算：账本成员共享的总预算与一级支出分类预算。
 *
 * <p>与交易一样按账本隔离；分类预算按一级支出分类汇总（包含子分类）。
 * 预算金额均为正数，版本号用于协作编辑时的乐观并发保护；清除预算保留一条
 * amount 为 NULL 且版本号递增的记录，使并发窗口也能发现变更。</p>
 */
@Service
@Transactional(readOnly = true)
public class BudgetService {

    private static final BigDecimal MAX_MONEY = new BigDecimal("9999999999999.99");

    private final JdbcTemplate jdbc;

    public BudgetService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 获取当前月预算概览（月份留空时取今天所在月）。
     */
    public MonthlyBudgetDto getMonthlyBudget(Long ledgerId, String month) {
        return getMonthlyBudget(ledgerId, month, AppClock.today());
    }

    /**
     * 指定「今天」的预算概览（便于确定性测试当日剩余天数与待发生支出）。
     */
    public MonthlyBudgetDto getMonthlyBudget(Long ledgerId, String month, LocalDate today) {
        YearMonth start = parseMonth(month == null || month.isEmpty()
                ? YearMonth.from(today).toString() : month);
        YearMonth previous = start.minusMonths(1);
        LocalDate end = start.atEndOfMonth();
        YearMonth todayMonth = YearMonth.from(today);
        long daysLeft = start.lengthOfMonth();
        if (start.isBefore(todayMonth)) {
            daysLeft = 0;
        } else if (start.equals(todayMonth)) {
            daysLeft -= today.getDayOfMonth() - 1;
        }

        List<MonthlyRow> monthly = jdbc.query(
                "SELECT amount, version FROM monthly_budgets WHERE ledger_id = ? AND budget_month = ?",
                (rs, rowNum) -> new MonthlyRow(rs.getBigDecimal("amount"), rs.getLong("version")),
                ledgerId, start.toString());
        long version = monthly.isEmpty() ? 0 : monthly.get(0).version();
        BigDecimal limit = monthly.isEmpty() ? null : monthly.get(0).amount();
        Long hasPrevious = jdbc.queryForObject(
                "SELECT COUNT(*) FROM monthly_budgets WHERE ledger_id = ? AND budget_month = ? AND amount IS NOT NULL",
                Long.class, ledgerId, previous.toString());

        MonthlyBudgetDto result = new MonthlyBudgetDto();
        result.setMonth(start.toString());
        result.setPreviousMonth(previous.toString());
        result.setToday(today.toString());
        result.setEndDate(end.toString());
        result.setDaysLeft(daysLeft);
        result.setVersion(version);
        result.setHasPrevious(hasPrevious != null && hasPrevious > 0);
        if (limit == null) {
            return result;
        }

        List<CategoryBudgetRow> categorySettings = jdbc.query(
                "SELECT cb.category_id, cb.amount, c.name FROM category_budgets cb "
                        + "LEFT JOIN categories c ON c.id = cb.category_id "
                        + "WHERE cb.ledger_id = ? AND cb.budget_month = ? ORDER BY cb.category_id",
                (rs, rowNum) -> new CategoryBudgetRow(
                        rs.getLong("category_id"), rs.getBigDecimal("amount"), rs.getString("name")),
                ledgerId, start.toString());

        Map<Long, long[]> byCategory = new HashMap<>();
        String todayText = today.toString();
        String endText = end.toString();
        long[] total = new long[2];
        jdbc.query(
                "SELECT COALESCE(parent_category_id, category_id, 0) AS category, amount, transaction_date "
                        + "FROM transactions WHERE ledger_id = ? AND deleted_at IS NULL AND type = 'EXPENSE' "
                        + "AND transaction_date >= ? AND transaction_date <= ?",
                rs -> {
                    long categoryId = rs.getLong("category");
                    long cents = toCents(rs.getBigDecimal("amount"));
                    String date = rs.getString("transaction_date");
                    if (date != null && date.length() > 10) {
                        date = date.substring(0, 10);
                    }
                    boolean pending = date != null && date.compareTo(todayText) > 0;
                    total[pending ? 1 : 0] += cents;
                    long[] spending = byCategory.computeIfAbsent(categoryId, key -> new long[2]);
                    spending[pending ? 1 : 0] += cents;
                },
                ledgerId, start.atDay(1).toString(), endText);

        result.setTotal(progress(toCents(limit), total[0], total[1], daysLeft));
        List<BudgetCategoryProgressDto> categories = new ArrayList<>();
        for (CategoryBudgetRow setting : categorySettings) {
            long[] spending = byCategory.getOrDefault(setting.categoryId(), new long[2]);
            BudgetCategoryProgressDto item = new BudgetCategoryProgressDto();
            fillProgress(item, toCents(setting.amount()), spending[0], spending[1], daysLeft);
            item.setCategoryId(setting.categoryId());
            item.setName(setting.name());
            categories.add(item);
        }
        result.setCategories(categories);
        return result;
    }

    /**
     * 保存或清除某月预算。expectedVersion 必须与当前版本一致，否则返回 409。
     */
    @Transactional
    public BudgetSaveResult saveBudget(Long ledgerId, BudgetUpdateRequest input) {
        YearMonth start = parseMonth(input.getMonth());
        if (input.getExpectedVersion() == null || input.getExpectedVersion() < 0) {
            throw new BusinessException("请提供预算版本");
        }
        long expectedVersion = input.getExpectedVersion();
        boolean clear = Boolean.TRUE.equals(input.getClear());
        boolean hasTotal = input.getTotal() != null && !input.getTotal().isEmpty();
        int categoryCount = input.getCategories() == null ? 0 : input.getCategories().size();

        Long totalCents = null;
        List<CategoryAmount> categoryAmounts = new ArrayList<>();
        if (clear) {
            if (hasTotal || categoryCount != 0 || expectedVersion == 0) {
                throw new BusinessException("请确认要清除的预算");
            }
        } else {
            long cents;
            try {
                cents = parseBudgetAmount(input.getTotal());
            } catch (BusinessException e) {
                throw new BusinessException("月预算须大于 0，最多两位小数");
            }
            if (cents <= 0) {
                throw new BusinessException("月预算须大于 0，最多两位小数");
            }
            totalCents = cents;
            long unallocated = cents;
            Set<Long> seen = new HashSet<>();
            if (input.getCategories() != null) {
                for (BudgetUpdateRequest.CategoryBudget category : input.getCategories()) {
                    long categoryId = category == null || category.getCategoryId() == null
                            ? 0L : category.getCategoryId();
                    long amount;
                    try {
                        amount = parseBudgetAmount(category == null ? null : category.getAmount());
                    } catch (BusinessException e) {
                        throw new BusinessException("分类预算须大于 0，最多两位小数");
                    }
                    if (amount <= 0) {
                        throw new BusinessException("分类预算须大于 0，最多两位小数");
                    }
                    if (amount > unallocated) {
                        throw new BusinessException("各分类的预算合计不能超过月预算");
                    }
                    unallocated -= amount;
                    if (!seen.add(categoryId)) {
                        throw new BusinessException("同一分类只能设置一次预算");
                    }
                    Long matching = jdbc.queryForObject(
                            "SELECT COUNT(*) FROM categories WHERE id = ? AND type = 'EXPENSE' AND parent_id IS NULL",
                            Long.class, categoryId);
                    if (matching == null || matching != 1) {
                        throw new BusinessException("请选择一级支出分类");
                    }
                    categoryAmounts.add(new CategoryAmount(categoryId, amount));
                }
            }
        }

        Long version = jdbc.queryForObject(
                "SELECT COALESCE(MAX(version), 0) FROM monthly_budgets WHERE ledger_id = ? AND budget_month = ?",
                Long.class, ledgerId, start.toString());
        long currentVersion = version == null ? 0 : version;
        if (currentVersion != expectedVersion) {
            throw new BusinessException("其他成员或窗口已修改预算，请核对最新版本。", "VERSION_CONFLICT");
        }
        long nextVersion = currentVersion + 1;
        BigDecimal totalYuan = totalCents == null ? null : BigDecimal.valueOf(totalCents, 2);
        int updated = jdbc.update(
                "UPDATE monthly_budgets SET amount = ?, version = ? WHERE ledger_id = ? AND budget_month = ?",
                totalYuan, nextVersion, ledgerId, start.toString());
        if (updated == 0) {
            jdbc.update(
                    "INSERT INTO monthly_budgets (ledger_id, budget_month, amount, version) VALUES (?, ?, ?, ?)",
                    ledgerId, start.toString(), totalYuan, nextVersion);
        }
        jdbc.update("DELETE FROM category_budgets WHERE ledger_id = ? AND budget_month = ?",
                ledgerId, start.toString());
        for (CategoryAmount category : categoryAmounts) {
            jdbc.update(
                    "INSERT INTO category_budgets (ledger_id, budget_month, category_id, amount) VALUES (?, ?, ?, ?)",
                    ledgerId, start.toString(), category.categoryId(),
                    BigDecimal.valueOf(category.cents(), 2));
        }
        return new BudgetSaveResult(nextVersion);
    }

    private YearMonth parseMonth(String month) {
        if (month == null || !month.matches("\\d{4}-\\d{2}")) {
            throw new BusinessException("预算月份须为 YYYY-MM");
        }
        try {
            YearMonth parsed = YearMonth.parse(month);
            if (parsed.getYear() < 2 || parsed.getYear() > 9998) {
                throw new BusinessException("预算月份须为 YYYY-MM");
            }
            return parsed;
        } catch (DateTimeParseException e) {
            throw new BusinessException("预算月份须为 YYYY-MM");
        }
    }

    /** 严格金额解析（元 → 分）：最多两位小数、禁止科学计数法、上限 9999999999999.99。 */
    private long parseBudgetAmount(String raw) {
        if (raw == null || raw.length() > 40 || raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0) {
            throw new BusinessException("金额格式无效");
        }
        BigDecimal value;
        try {
            value = new BigDecimal(raw);
        } catch (NumberFormatException e) {
            throw new BusinessException("金额格式无效");
        }
        if (value.setScale(2, RoundingMode.HALF_UP).compareTo(value) != 0
                || value.abs().compareTo(MAX_MONEY) > 0) {
            throw new BusinessException("金额格式无效");
        }
        try {
            return value.movePointRight(2).longValueExact();
        } catch (ArithmeticException e) {
            throw new BusinessException("金额格式无效");
        }
    }

    private BudgetProgressDto progress(long limitCents, long actualCents, long pendingCents, long days) {
        BudgetProgressDto dto = new BudgetProgressDto();
        fillProgress(dto, limitCents, actualCents, pendingCents, days);
        return dto;
    }

    private void fillProgress(BudgetProgressDto dto, long limitCents, long actualCents,
                              long pendingCents, long days) {
        long remaining = limitCents - actualCents;
        long daily = days > 0 && remaining > 0 ? remaining / days : 0;
        long percent = limitCents == 0 ? 0 : BigDecimal.valueOf(actualCents)
                .multiply(BigDecimal.valueOf(100))
                .divideToIntegralValue(BigDecimal.valueOf(limitCents))
                .longValue();
        dto.setAmount(formatCents(limitCents));
        dto.setSpent(formatCents(actualCents));
        dto.setPending(formatCents(pendingCents));
        dto.setRemaining(formatCents(remaining));
        dto.setDaily(formatCents(daily));
        dto.setPercent(percent);
    }

    private static long toCents(BigDecimal amount) {
        if (amount == null) {
            return 0L;
        }
        return amount.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
    }

    private static String formatCents(long cents) {
        return BigDecimal.valueOf(cents, 2).toPlainString();
    }

    private record MonthlyRow(BigDecimal amount, long version) {}

    private record CategoryBudgetRow(long categoryId, BigDecimal amount, String name) {}

    private record CategoryAmount(long categoryId, long cents) {}
}
