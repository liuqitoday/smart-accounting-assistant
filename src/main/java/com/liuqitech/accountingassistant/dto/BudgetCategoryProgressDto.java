package com.liuqitech.accountingassistant.dto;

/**
 * 分类预算进度（按一级支出分类汇总，包含子分类）。
 */
public class BudgetCategoryProgressDto extends BudgetProgressDto {
    private Long categoryId;
    private String name;

    public Long getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }
}
