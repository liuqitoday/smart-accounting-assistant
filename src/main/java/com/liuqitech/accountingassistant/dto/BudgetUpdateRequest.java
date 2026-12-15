package com.liuqitech.accountingassistant.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * 月度预算保存请求（总预算与可选的一级支出分类预算）。
 */
public class BudgetUpdateRequest {

    private String month;
    private Long expectedVersion;
    private Boolean clear;
    private String total;
    private List<CategoryBudget> categories = new ArrayList<>();

    public String getMonth() {
        return month;
    }

    public void setMonth(String month) {
        this.month = month;
    }

    public Long getExpectedVersion() {
        return expectedVersion;
    }

    public void setExpectedVersion(Long expectedVersion) {
        this.expectedVersion = expectedVersion;
    }

    public Boolean getClear() {
        return clear;
    }

    public void setClear(Boolean clear) {
        this.clear = clear;
    }

    public String getTotal() {
        return total;
    }

    public void setTotal(String total) {
        this.total = total;
    }

    public List<CategoryBudget> getCategories() {
        return categories;
    }

    public void setCategories(List<CategoryBudget> categories) {
        this.categories = categories;
    }

    public static class CategoryBudget {
        private Long categoryId;
        private String amount;

        public CategoryBudget() {}

        public CategoryBudget(Long categoryId, String amount) {
            this.categoryId = categoryId;
            this.amount = amount;
        }

        public Long getCategoryId() {
            return categoryId;
        }

        public void setCategoryId(Long categoryId) {
            this.categoryId = categoryId;
        }

        public String getAmount() {
            return amount;
        }

        public void setAmount(String amount) {
            this.amount = amount;
        }
    }
}
