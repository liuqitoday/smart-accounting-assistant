package com.liuqitech.accountingassistant.dto;

/**
 * 月度预算保存结果（新版本号）。
 */
public class BudgetSaveResult {
    private long version;

    public BudgetSaveResult() {}

    public BudgetSaveResult(long version) {
        this.version = version;
    }

    public long getVersion() {
        return version;
    }

    public void setVersion(long version) {
        this.version = version;
    }
}
