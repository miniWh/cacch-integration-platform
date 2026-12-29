package com.cacch.integration.common.constant.wecom;

/**
 * 企微通讯录成员接口路径常量
 *
 * <p>仅维护 PATH，不包含业务参数与凭证。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
public final class WeComUserPathConstants {

    private WeComUserPathConstants() {
    }

    /**
     * 通讯录成员接口根路径
     */
    private static final String USER_BASE = "https://qyapi.weixin.qq.com/cgi-bin/user";

    /**
     * 读取成员详情（GET，access_token 与 userid 占位）
     */
    public static final String USER_GET = USER_BASE + "/get?access_token=%s&userid=%s";

    /**
     * 创建成员（POST，access_token 占位）
     */
    public static final String USER_CREATE = USER_BASE + "/create?access_token=%s";

    /**
     * 更新成员（POST，access_token 占位）
     */
    public static final String USER_UPDATE = USER_BASE + "/update?access_token=%s";

    /**
     * 删除成员（GET，access_token 与 userid 占位）
     */
    public static final String USER_DELETE = USER_BASE + "/delete?access_token=%s&userid=%s";
}
