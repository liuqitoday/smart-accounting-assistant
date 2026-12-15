package com.liuqitech.accountingassistant.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 一次已确认的 CSV 导入回执摘要（用于导入记录与撤销入口，不含逐行明细）。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ImportReceipt {
    private String receiptId;
    private String batchId;
    private String importedAt;
    private Boolean undone;
    private String undoId;
    private int totalRows;
    private int createdCount;
    private int updatedCount;
    private int skippedCount;
    private int duplicateCount;
    private int errorCount;

    public String getReceiptId() {
        return receiptId;
    }

    public void setReceiptId(String receiptId) {
        this.receiptId = receiptId;
    }

    public String getBatchId() {
        return batchId;
    }

    public void setBatchId(String batchId) {
        this.batchId = batchId;
    }

    public String getImportedAt() {
        return importedAt;
    }

    public void setImportedAt(String importedAt) {
        this.importedAt = importedAt;
    }

    public Boolean getUndone() {
        return undone;
    }

    public void setUndone(Boolean undone) {
        this.undone = undone;
    }

    public String getUndoId() {
        return undoId;
    }

    public void setUndoId(String undoId) {
        this.undoId = undoId;
    }

    public int getTotalRows() {
        return totalRows;
    }

    public void setTotalRows(int totalRows) {
        this.totalRows = totalRows;
    }

    public int getCreatedCount() {
        return createdCount;
    }

    public void setCreatedCount(int createdCount) {
        this.createdCount = createdCount;
    }

    public int getUpdatedCount() {
        return updatedCount;
    }

    public void setUpdatedCount(int updatedCount) {
        this.updatedCount = updatedCount;
    }

    public int getSkippedCount() {
        return skippedCount;
    }

    public void setSkippedCount(int skippedCount) {
        this.skippedCount = skippedCount;
    }

    public int getDuplicateCount() {
        return duplicateCount;
    }

    public void setDuplicateCount(int duplicateCount) {
        this.duplicateCount = duplicateCount;
    }

    public int getErrorCount() {
        return errorCount;
    }

    public void setErrorCount(int errorCount) {
        this.errorCount = errorCount;
    }
}
