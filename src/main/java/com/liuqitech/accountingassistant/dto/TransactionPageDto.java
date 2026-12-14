package com.liuqitech.accountingassistant.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/**
 * 交易列表分页响应。仅在请求 summaries=1 时附带 totals 与 daySummaries；
 * daySummaries 只覆盖当前页出现的日期，但金额是筛选范围内的整日合计。
 */
public class TransactionPageDto extends PageResponseDto<TransactionDto> {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private TransactionTotalsDto totals;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Map<String, TransactionTotalsDto> daySummaries;

    public TransactionPageDto() {}

    public TransactionPageDto(java.util.List<TransactionDto> content, long totalElements, int totalPages,
                              int size, int number, boolean first, boolean last) {
        super(content, totalElements, totalPages, size, number, first, last);
    }

    public TransactionTotalsDto getTotals() {
        return totals;
    }

    public void setTotals(TransactionTotalsDto totals) {
        this.totals = totals;
    }

    public Map<String, TransactionTotalsDto> getDaySummaries() {
        return daySummaries;
    }

    public void setDaySummaries(Map<String, TransactionTotalsDto> daySummaries) {
        this.daySummaries = daySummaries;
    }
}
