package com.liuqitech.accountingassistant.controller;

import com.liuqitech.accountingassistant.dto.ApiResponse;
import com.liuqitech.accountingassistant.dto.BudgetSaveResult;
import com.liuqitech.accountingassistant.dto.BudgetUpdateRequest;
import com.liuqitech.accountingassistant.dto.MonthlyBudgetDto;
import com.liuqitech.accountingassistant.interceptor.LedgerContext;
import com.liuqitech.accountingassistant.service.BudgetService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 月度预算控制器（账本成员共享；读仅需成员，写需可编辑及以上）。
 */
@RestController
@RequestMapping("/api/budgets")
public class BudgetController {

    private static final Logger logger = LoggerFactory.getLogger(BudgetController.class);

    private final BudgetService budgetService;

    public BudgetController(BudgetService budgetService) {
        this.budgetService = budgetService;
    }

    @GetMapping
    public ApiResponse<MonthlyBudgetDto> getBudget(
            @RequestParam(required = false) String month,
            HttpServletRequest request) {
        Long ledgerId = LedgerContext.ledgerId(request);
        logger.debug("获取账本 {} 的月度预算，月份: {}", ledgerId, month);
        return ApiResponse.success(budgetService.getMonthlyBudget(ledgerId, month));
    }

    @PutMapping
    public ApiResponse<BudgetSaveResult> saveBudget(
            @RequestBody BudgetUpdateRequest input,
            HttpServletRequest request) {
        Long ledgerId = LedgerContext.ledgerId(request);
        logger.info("用户 {} 保存账本 {} 的月度预算: {}", LedgerContext.username(request), ledgerId, input.getMonth());
        return ApiResponse.success(budgetService.saveBudget(ledgerId, input));
    }
}
