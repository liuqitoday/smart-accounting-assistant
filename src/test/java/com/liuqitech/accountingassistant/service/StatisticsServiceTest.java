package com.liuqitech.accountingassistant.service;

import com.liuqitech.accountingassistant.dto.CategoryStatisticsDto;
import com.liuqitech.accountingassistant.dto.StatisticsSummaryDto;
import com.liuqitech.accountingassistant.dto.TrendDataDto;
import com.liuqitech.accountingassistant.dto.analysis.AnalysisBreakdownFact;
import com.liuqitech.accountingassistant.dto.analysis.AnalysisDateRange;
import com.liuqitech.accountingassistant.dto.analysis.AnalysisTrendFact;
import com.liuqitech.accountingassistant.dto.analysis.NormalizedAnalysisQuery;
import com.liuqitech.accountingassistant.enums.AnalysisDimension;
import com.liuqitech.accountingassistant.enums.AnalysisTimeGrain;
import com.liuqitech.accountingassistant.enums.TransactionType;
import com.liuqitech.accountingassistant.exception.BusinessException;
import com.liuqitech.accountingassistant.mapper.TransactionMapper;
import com.liuqitech.accountingassistant.repository.TransactionRepository;
import com.liuqitech.accountingassistant.service.analysis.AnalysisReadService;
import com.liuqitech.accountingassistant.util.AppClock;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StatisticsServiceTest {

    @Test
    void lastMonthCoversTheCompletePreviousCalendarMonth() {
        StatisticsService service = service();
        LocalDate now = AppClock.today();

        assertThat(service.calculateDateRange("last_month")).containsExactly(
                now.minusMonths(1).withDayOfMonth(1),
                now.withDayOfMonth(1).minusDays(1));
    }

    @Test
    void summaryExposesTheComparisonRangeActuallyUsedForChangePercentages() {
        AnalysisReadService readService = mock(AnalysisReadService.class);
        when(readService.summary(eq(7L), any(), any(), any()))
                .thenReturn(new AnalysisReadService.SummaryAmounts(
                        new BigDecimal("100.00"), new BigDecimal("40.00"), 3L,
                        new BigDecimal("80.00"), new BigDecimal("50.00")));
        StatisticsService service = new StatisticsService(
                mock(TransactionRepository.class), mock(TransactionMapper.class), readService);

        StatisticsSummaryDto summary = service.getSummary(7L, "current_month");
        LocalDate start = LocalDate.parse(summary.getPeriodStart());
        LocalDate end = LocalDate.parse(summary.getPeriodEnd());
        long days = ChronoUnit.DAYS.between(start, end) + 1;

        assertThat(summary.getPreviousEnd()).isEqualTo(start.minusDays(1).toString());
        assertThat(summary.getPreviousStart()).isEqualTo(start.minusDays(days).toString());
        assertThat(summary.getIncomeChangePct()).isEqualTo(25.0);
        assertThat(summary.getExpenseChangePct()).isEqualTo(-20.0);
    }

    @Test
    void customRangeSummaryUsesEqualLengthPrecedingRangeAndRejectsInvalidDates() {
        LocalDate start = LocalDate.of(2024, 2, 29);
        LocalDate end = LocalDate.of(2024, 3, 1);
        AnalysisReadService readService = mock(AnalysisReadService.class);
        when(readService.summary(7L, start, end, LocalDate.of(2024, 2, 27)))
                .thenReturn(new AnalysisReadService.SummaryAmounts(
                        new BigDecimal("5.70"), new BigDecimal("5.70"), 2L,
                        new BigDecimal("1.00"), new BigDecimal("1.00")));
        StatisticsService service = new StatisticsService(
                mock(TransactionRepository.class), mock(TransactionMapper.class), readService);

        LocalDate[] range = service.resolveDateRange("custom", start, end);
        assertThat(range).containsExactly(start, end);
        StatisticsSummaryDto summary = service.getSummary(7L, range[0], range[1]);
        assertThat(summary.getPeriodStart()).isEqualTo("2024-02-29");
        assertThat(summary.getPeriodEnd()).isEqualTo("2024-03-01");
        assertThat(summary.getPreviousStart()).isEqualTo("2024-02-27");
        assertThat(summary.getPreviousEnd()).isEqualTo("2024-02-28");
        assertThat(summary.getTransactionCount()).isEqualTo(2);

        // 366 天跨度（含首尾 366 个自然日）允许，再长一日即拒绝
        assertThat(service.resolveDateRange("custom",
                LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31))).containsExactly(
                LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31));
        for (LocalDate[] invalid : new LocalDate[][]{
                {null, end},
                {start, null},
                {end, start},
                {LocalDate.of(2024, 1, 1), LocalDate.of(2025, 1, 1)},
                {LocalDate.of(1, 1, 1), LocalDate.of(1, 1, 2)}}) {
            assertThatThrownBy(() -> service.resolveDateRange("custom", invalid[0], invalid[1]))
                    .isInstanceOf(BusinessException.class);
        }
        assertThatThrownBy(() -> service.resolveDateRange("custom", null, end))
                .hasMessageContaining("请明确有效的起止日期");
        assertThatThrownBy(() -> service.resolveDateRange("custom",
                LocalDate.of(2024, 1, 1), LocalDate.of(2025, 1, 1)))
                .hasMessageContaining("最多支持 366 天");
    }

    @Test
    void customRangeFlowsThroughCategoryTrendAndTopExpenseQueries() {
        LocalDate start = LocalDate.of(2024, 2, 29);
        LocalDate end = LocalDate.of(2024, 3, 1);
        AnalysisReadService readService = mock(AnalysisReadService.class);
        when(readService.breakdown(eq(7L), any())).thenReturn(new AnalysisBreakdownFact(
                List.of(new AnalysisBreakdownFact.Row(1L, "餐饮", null, new BigDecimal("5.70"), 2L)),
                new BigDecimal("5.70"), false));
        when(readService.trend(eq(7L), any())).thenReturn(new AnalysisTrendFact(
                List.of(new AnalysisTrendFact.Point("2024-02", BigDecimal.ZERO,
                        new BigDecimal("2.30"), null, 1L))));
        TransactionRepository repository = mock(TransactionRepository.class);
        when(repository.findTop5ByLedgerIdAndTypeAndTransactionDateBetweenOrderByAmountDesc(
                7L, "EXPENSE", "2024-02-29", "2024-03-01")).thenReturn(List.of());
        StatisticsService service = new StatisticsService(
                repository, mock(TransactionMapper.class), readService);

        List<CategoryStatisticsDto> categories = service.getByCategory(7L, start, end, TransactionType.EXPENSE);
        assertThat(categories).hasSize(1);
        assertThat(categories.get(0).getAmount()).isEqualByComparingTo("5.70");
        assertThat(categories.get(0).getPercentage()).isEqualByComparingTo("100.00");

        List<TrendDataDto> monthly = service.getMonthlyTrend(7L, start, end);
        List<TrendDataDto> daily = service.getDailyTrend(7L, start, end);
        assertThat(monthly).extracting(TrendDataDto::getMonth).containsExactly("2024-02");
        assertThat(daily).extracting(TrendDataDto::getMonth).containsExactly("2024-02");
        assertThat(service.getTopExpenses(7L, start, end)).isEmpty();

        ArgumentCaptor<NormalizedAnalysisQuery> queries = ArgumentCaptor.forClass(NormalizedAnalysisQuery.class);
        verify(readService, org.mockito.Mockito.times(2)).trend(eq(7L), queries.capture());
        assertThat(queries.getAllValues()).extracting(NormalizedAnalysisQuery::timeGrain)
                .containsExactly(AnalysisTimeGrain.MONTH, AnalysisTimeGrain.DAY);
        assertThat(queries.getAllValues()).allSatisfy(query ->
                assertThat(query.period()).isEqualTo(new AnalysisDateRange(start, end)));
        ArgumentCaptor<NormalizedAnalysisQuery> breakdown = ArgumentCaptor.forClass(NormalizedAnalysisQuery.class);
        verify(readService).breakdown(eq(7L), breakdown.capture());
        assertThat(breakdown.getValue().dimension()).isEqualTo(AnalysisDimension.PARENT_CATEGORY);
        assertThat(breakdown.getValue().period()).isEqualTo(new AnalysisDateRange(start, end));
        verify(repository).findTop5ByLedgerIdAndTypeAndTransactionDateBetweenOrderByAmountDesc(
                7L, "EXPENSE", "2024-02-29", "2024-03-01");
    }

    private StatisticsService service() {
        return new StatisticsService(
                mock(TransactionRepository.class), mock(TransactionMapper.class),
                mock(AnalysisReadService.class));
    }
}
