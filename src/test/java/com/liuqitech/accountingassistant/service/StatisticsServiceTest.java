package com.liuqitech.accountingassistant.service;

import com.liuqitech.accountingassistant.dto.StatisticsSummaryDto;
import com.liuqitech.accountingassistant.mapper.TransactionMapper;
import com.liuqitech.accountingassistant.repository.TransactionRepository;
import com.liuqitech.accountingassistant.service.analysis.AnalysisReadService;
import com.liuqitech.accountingassistant.util.AppClock;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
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

    private StatisticsService service() {
        return new StatisticsService(
                mock(TransactionRepository.class), mock(TransactionMapper.class),
                mock(AnalysisReadService.class));
    }
}
