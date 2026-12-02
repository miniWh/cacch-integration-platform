package com.cacch.integration.integration.nc.client.dto;

import com.cacch.integration.common.constant.nc.NcConstants;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 用友 NC 视图数据查询响应
 *
 * <p>视图查询响应不含 code 字段，成功与否仅以 success=true 判定，
 * 故覆写 {@link NcBaseResponse#isSuccess()}。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@EqualsAndHashCode(callSuper = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class NcViewQueryResponse extends NcBaseResponse<NcViewQueryData> {

    /**
     * 是否成功（success=true）
     *
     * @return true 表示成功
     */
    @Override
    public boolean isSuccess() {
        return NcConstants.SUCCESS_FLAG_TRUE.equalsIgnoreCase(getSuccess());
    }
}
