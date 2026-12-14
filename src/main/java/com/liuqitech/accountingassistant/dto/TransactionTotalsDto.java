package com.liuqitech.accountingassistant.dto;

import com.liuqitech.accountingassistant.enums.TransactionType;

import java.math.BigDecimal;

/**
 * 交易筛选结果的汇总。转账计入笔数与待发生笔数，但不计入收入/支出，
 * 与统计口径一致。
 */
public class TransactionTotalsDto {

    private long count;
    private BigDecimal income = BigDecimal.ZERO;
    private BigDecimal expense = BigDecimal.ZERO;
    /** 交易日期晚于今天的笔数。 */
    private long future;

    public long getCount() {
        return count;
    }

    public void setCount(long count) {
        this.count = count;
    }

    public BigDecimal getIncome() {
        return income;
    }

    public void setIncome(BigDecimal income) {
        this.income = income;
    }

    public BigDecimal getExpense() {
        return expense;
    }

    public void setExpense(BigDecimal expense) {
        this.expense = expense;
    }

    public long getFuture() {
        return future;
    }

    public void setFuture(long future) {
        this.future = future;
    }

    /** 累加一组按类型聚合后的金额与笔数。 */
    public void add(TransactionType type, BigDecimal amount, long rows, boolean futureDate) {
        count += rows;
        if (futureDate) {
            future += rows;
        }
        if (type == TransactionType.INCOME) {
            income = income.add(amount == null ? BigDecimal.ZERO : amount);
        } else if (type == TransactionType.EXPENSE) {
            expense = expense.add(amount == null ? BigDecimal.ZERO : amount);
        }
    }
}
