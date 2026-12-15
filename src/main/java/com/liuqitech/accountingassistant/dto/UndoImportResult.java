package com.liuqitech.accountingassistant.dto;

/**
 * 撤销 CSV 导入新增交易的结果
 */
public class UndoImportResult {
    private int undoneCount;

    public UndoImportResult() {}

    public UndoImportResult(int undoneCount) {
        this.undoneCount = undoneCount;
    }

    public int getUndoneCount() {
        return undoneCount;
    }

    public void setUndoneCount(int undoneCount) {
        this.undoneCount = undoneCount;
    }
}
