package com.liuqitech.accountingassistant.mcp;

import com.liuqitech.accountingassistant.dto.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 前端据此提示“服务未开放/已开放”，不代表当前用户是否拥有可用连接。 */
@RestController
@RequestMapping("/api/mcp")
public class McpStatusController {
    private final boolean enabled;

    public McpStatusController(@Value("${spring.ai.mcp.server.enabled:true}") boolean enabled) {
        this.enabled = enabled;
    }

    @ModelAttribute
    public void noCache(HttpServletResponse response) { response.setHeader("Cache-Control", "no-store"); }

    @GetMapping("/status")
    public ApiResponse<Status> status() {
        return ApiResponse.success(new Status(enabled));
    }

    public record Status(boolean enabled) { }
}
