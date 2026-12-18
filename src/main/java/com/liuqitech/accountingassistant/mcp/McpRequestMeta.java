package com.liuqitech.accountingassistant.mcp;

/** HTTP 层记录的一次 MCP 调用来源信息；所有字段均经过长度限制和控制字符清洗。 */
public record McpRequestMeta(String clientName, String clientVersion, String protocolVersion,
                             String userAgent, String clientIp) {

    public static final String CONTEXT_KEY = McpRequestMeta.class.getName();
    public static final McpRequestMeta EMPTY = new McpRequestMeta(null, null, null, null, null);
}
