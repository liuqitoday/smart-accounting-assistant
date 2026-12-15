package com.liuqitech.accountingassistant.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * 月度预算概览与进度。
 */
public class MonthlyBudgetDto {
    private String month;
    private String previousMonth;
    private String today;
    private String endDate;
    private long daysLeft;
    private long version;
    private boolean hasPrevious;
    private BudgetProgressDto total;
    private List<BudgetCategoryProgressDto> categories = new ArrayList<>();

    public String getMonth() {
        return month;
    }

    public void setMonth(String month) {
        this.month = month;
    }

    public String getPreviousMonth() {
        return previousMonth;
    }

    public void setPreviousMonth(String previousMonth) {
        this.previousMonth = previousMonth;
    }

    public String getToday() {
        return today;
    }

    public void setToday(String today) {
        this.today = today;
    }

    public String getEndDate() {
        return endDate;
    }

    public void setEndDate(String endDate) {
        this.endDate = endDate;
    }

    public long getDaysLeft() {
        return daysLeft;
    }

    public void setDaysLeft(long daysLeft) {
        this.daysLeft = daysLeft;
    }

    public long getVersion() {
        return version;
    }

    public void setVersion(long version) {
        this.version = version;
    }

    public boolean isHasPrevious() {
        return hasPrevious;
    }

    public void setHasPrevious(boolean hasPrevious) {
        this.hasPrevious = hasPrevious;
    }

    public BudgetProgressDto getTotal() {
        return total;
    }

    public void setTotal(BudgetProgressDto total) {
        this.total = total;
    }

    public List<BudgetCategoryProgressDto> getCategories() {
        return categories;
    }

    public void setCategories(List<BudgetCategoryProgressDto> categories) {
        this.categories = categories;
    }
}
