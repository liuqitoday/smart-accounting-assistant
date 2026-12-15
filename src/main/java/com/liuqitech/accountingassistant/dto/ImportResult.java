package com.liuqitech.accountingassistant.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.ArrayList;
import java.util.List;

/**
 * CSV导入结果
 */
public class ImportResult {

    /** 预览有效时返回的核对令牌，确认导入必须携带。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String previewToken;
    /** 确认导入后可用于撤销本次新增交易的编号。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String undoId;
    /** 确认回执编号（即本次预览令牌），用于导入记录去重与核对。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String receiptId;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String batchId;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String importedAt;
    /** 该批次新增交易已被撤销时为 true。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean undone;
    private int totalRows;
    private int createdCount;
    private int updatedCount;
    /** 同一批次重试时已成功且内容未变的行数，以及被判定为疑似重复而跳过的行数。 */
    private int skippedCount;
    private int duplicateCount;
    private List<ImportDuplicate> duplicates = new ArrayList<>();
    private int errorCount;
    private List<ImportError> errors = new ArrayList<>();

    public ImportResult() {}

    // Getters and Setters
    public String getPreviewToken() {
        return previewToken;
    }

    public void setPreviewToken(String previewToken) {
        this.previewToken = previewToken;
    }

    public String getUndoId() {
        return undoId;
    }

    public void setUndoId(String undoId) {
        this.undoId = undoId;
    }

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

    public List<ImportDuplicate> getDuplicates() {
        return duplicates;
    }

    public void setDuplicates(List<ImportDuplicate> duplicates) {
        this.duplicates = duplicates;
    }

    public int getErrorCount() {
        return errorCount;
    }

    public void setErrorCount(int errorCount) {
        this.errorCount = errorCount;
    }

    public List<ImportError> getErrors() {
        return errors;
    }

    public void setErrors(List<ImportError> errors) {
        this.errors = errors;
    }

    /**
     * 疑似重复行详情
     */
    public static class ImportDuplicate {
        private int row;
        private Long transactionId;
        private int sourceRow;
        private String date;
        private String amount;
        private String description;

        public ImportDuplicate() {}

        public ImportDuplicate(int row, Long transactionId, int sourceRow, String date,
                               String amount, String description) {
            this.row = row;
            this.transactionId = transactionId;
            this.sourceRow = sourceRow;
            this.date = date;
            this.amount = amount;
            this.description = description;
        }

        public int getRow() {
            return row;
        }

        public void setRow(int row) {
            this.row = row;
        }

        public Long getTransactionId() {
            return transactionId;
        }

        public void setTransactionId(Long transactionId) {
            this.transactionId = transactionId;
        }

        public int getSourceRow() {
            return sourceRow;
        }

        public void setSourceRow(int sourceRow) {
            this.sourceRow = sourceRow;
        }

        public String getDate() {
            return date;
        }

        public void setDate(String date) {
            this.date = date;
        }

        public String getAmount() {
            return amount;
        }

        public void setAmount(String amount) {
            this.amount = amount;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }
    }

    /**
     * 导入错误详情
     */
    public static class ImportError {
        private int row;
        private String field;
        private String message;

        public ImportError() {}

        public ImportError(int row, String field, String message) {
            this.row = row;
            this.field = field;
            this.message = message;
        }

        public int getRow() {
            return row;
        }

        public void setRow(int row) {
            this.row = row;
        }

        public String getField() {
            return field;
        }

        public void setField(String field) {
            this.field = field;
        }

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }
    }
}
