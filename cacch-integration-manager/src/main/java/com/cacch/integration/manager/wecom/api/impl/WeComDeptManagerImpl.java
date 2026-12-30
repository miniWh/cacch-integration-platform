package com.cacch.integration.manager.wecom.api.impl;

import com.cacch.integration.common.config.wecom.WeComAppConfig;
import com.cacch.integration.common.config.wecom.WeComProperties;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptDetailInfo;
import com.cacch.integration.integration.wecom.client.dto.dept.WeComDeptIdInfo;
import com.cacch.integration.manager.wecom.api.IWeComDeptManager;
import com.cacch.integration.manager.wecom.api.IWeComTokenManager;
import com.cacch.integration.service.wecom.api.IWeComDeptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 企微通讯录部门编排实现
 *
 * <p>与部门推送链路保持一致，固定使用通讯录应用（wecom.apps app-key=address-book）
 * 的 access_token。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeComDeptManagerImpl implements IWeComDeptManager {

    private static final String BIZ = "WeComDept";

    private final IWeComDeptService weComDeptService;
    private final IWeComTokenManager weComTokenManager;
    private final WeComProperties weComProperties;

    @Override
    public List<WeComDeptIdInfo> listDeptId(Long parentId) {
        return weComDeptService.listDeptSimple(accessToken(), parentId);
    }

    @Override
    public WeComDeptDetailInfo getDept(long wecomDeptId) {
        return weComDeptService.getDept(accessToken(), wecomDeptId);
    }

    /**
     * 获取通讯录应用 access_token
     *
     * @return access_token
     */
    private String accessToken() {
        WeComAppConfig appConfig = weComProperties.findAddressBookApp()
                .orElseThrow(() -> {
                    log.info("【{}】查询部门终止, reason=未配置企微通讯录应用", BIZ);
                    return new BizException(ResultCode.PARAM_INVALID, "未配置企微通讯录应用（wecom.apps app-key=address-book）");
                });
        return weComTokenManager.getAccessToken(appConfig.getCorpid(), appConfig.getAppKey());
    }
}
