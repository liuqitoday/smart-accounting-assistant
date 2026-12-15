package com.liuqitech.accountingassistant.dto;

/**
 * 撤销 CSV 导入新增交易的请求
 */
public class UndoImportRequest {
    private String undoId;

    public String getUndoId() {
        return undoId;
    }

    public void setUndoId(String undoId) {
        this.undoId = undoId;
    }
}
