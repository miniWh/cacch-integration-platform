package com.cacch.integration.common.exception.wecom;

import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import lombok.Getter;

/**
 * 企微通讯录部门接口业务异常 —— 携带企微原始 errcode，供调用方区分可重试与业务失败
 *
 * @author hongfu_zhou@cacch.com
 */
@Getter
public class WeComDeptBizException extends BizException {

    /**
     * 企微返回的 errcode
     */
    private final int errCode;

    /**
     * 通过企微 errcode 与原始描述创建异常
     *
     * @param errCode 企微 errcode
     * @param errMsg  企微 errmsg
     */
    public WeComDeptBizException(int errCode, String errMsg) {
        super(ResultCode.INTEGRATION_ERROR, String.format("企业微信通讯录部门接口失败, errcode=%d, errmsg=%s", errCode, errMsg));
        this.errCode = errCode;
    }
}
