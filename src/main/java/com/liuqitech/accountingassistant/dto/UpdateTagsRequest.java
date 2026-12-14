package com.liuqitech.accountingassistant.dto;

import java.util.List;

/**
 * 更新交易标签请求
 */
public class UpdateTagsRequest {

    private List<Long> tagIds;
    /** 编辑前看到的版本号；省略则不做并发冲突校验。 */
    private Long expectedVersion;

    public UpdateTagsRequest() {}

    public UpdateTagsRequest(List<Long> tagIds) {
        this.tagIds = tagIds;
    }

    public List<Long> getTagIds() {
        return tagIds;
    }

    public void setTagIds(List<Long> tagIds) {
        this.tagIds = tagIds;
    }

    public Long getExpectedVersion() {
        return expectedVersion;
    }

    public void setExpectedVersion(Long expectedVersion) {
        this.expectedVersion = expectedVersion;
    }
}
