package com.cacch.integration.common.constant.wecom;

/**
 * 企微通讯录成员接口业务常量
 *
 * <p>仅维护成员接口专属枚举与错误码，不含路径与凭证。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class WeComUserConstants {

    private WeComUserConstants() {
    }

    /**
     * 成员已存在（创建成员时 userid 冲突）
     */
    public static final int ERR_USER_ALREADY_EXIST = 60102;

    /**
     * 成员不存在（更新 / 删除成员时 userid 未找到）
     */
    public static final int ERR_USER_NOT_EXIST = 60111;
}
