package com.liuqitech.accountingassistant.dto;

import java.util.ArrayList;
import java.util.List;

public class GenerateRecurringBillsResult {

    private int processedRuleCount;
    private int generatedCount;
    private int skippedCount;
    private int truncatedRuleCount;
    private boolean truncated;
    private int failedRuleCount;
    private final List<Long> generatedTransactionIds = new ArrayList<>();
    private final List<Long> failedRuleIds = new ArrayList<>();

    public int getProcessedRuleCount() {
        return processedRuleCount;
    }

    public void setProcessedRuleCount(int processedRuleCount) {
        this.processedRuleCount = processedRuleCount;
    }

    public int getGeneratedCount() {
        return generatedCount;
    }

    public void setGeneratedCount(int generatedCount) {
        this.generatedCount = generatedCount;
    }

    public int getSkippedCount() {
        return skippedCount;
    }

    public void setSkippedCount(int skippedCount) {
        this.skippedCount = skippedCount;
    }

    public int getTruncatedRuleCount() {
        return truncatedRuleCount;
    }

    public void setTruncatedRuleCount(int truncatedRuleCount) {
        this.truncatedRuleCount = truncatedRuleCount;
        this.truncated = truncatedRuleCount > 0;
    }

    public boolean isTruncated() {
        return truncated;
    }

    public void setTruncated(boolean truncated) {
        this.truncated = truncated;
    }

    public int getFailedRuleCount() {
        return failedRuleCount;
    }

    public void setFailedRuleCount(int failedRuleCount) {
        this.failedRuleCount = failedRuleCount;
    }

    public List<Long> getGeneratedTransactionIds() {
        return generatedTransactionIds;
    }

    public List<Long> getFailedRuleIds() {
        return failedRuleIds;
    }

    public void addFailedRule(Long ruleId) {
        failedRuleCount++;
        if (ruleId != null) {
            failedRuleIds.add(ruleId);
        }
    }

    public void addProcessedRule() {
        processedRuleCount++;
    }

    public void addGenerated(Long transactionId) {
        generatedCount++;
        generatedTransactionIds.add(transactionId);
    }

    public void addSkipped() {
        skippedCount++;
    }

    public void addTruncatedRule() {
        truncatedRuleCount++;
        truncated = true;
    }

    public void merge(GenerateRecurringBillsResult other) {
        this.processedRuleCount += other.processedRuleCount;
        this.generatedCount += other.generatedCount;
        this.skippedCount += other.skippedCount;
        this.truncatedRuleCount += other.truncatedRuleCount;
        this.truncated = this.truncated || other.truncated;
        this.failedRuleCount += other.failedRuleCount;
        this.generatedTransactionIds.addAll(other.generatedTransactionIds);
        this.failedRuleIds.addAll(other.failedRuleIds);
    }
}
