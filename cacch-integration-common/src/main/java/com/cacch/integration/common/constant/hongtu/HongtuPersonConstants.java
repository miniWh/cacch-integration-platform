package com.cacch.integration.common.constant.hongtu;

/**
 * 鸿图（旷视）人员模块业务参数常量
 *
 * @author hongfu_zhou@cacch.com
 */
public final class HongtuPersonConstants {

    private HongtuPersonConstants() {
    }

    /**
     * 业务成功码（响应 code 为 0 表示成功）
     */
    public static final int SUCCESS_CODE = 0;

    /**
     * 签名使用的请求方法（全大写）
     */
    public static final String HTTP_METHOD_POST = "POST";

    /**
     * 无 query 参数时参与签名的空串
     */
    public static final String EMPTY_QUERY_PARAM = "";

    /**
     * 签名串各段分隔符
     */
    public static final String SIGN_SEPARATOR = "-";

    /**
     * 请求体为空时参与签名的 JSON 串
     */
    public static final String EMPTY_BODY_JSON = "{}";

    /**
     * 请求头：客户端本地 unix 毫秒时间戳
     */
    public static final String HEADER_TIMESTAMP = "ctimestamp";

    /**
     * 请求头：随机串（可含字母）
     */
    public static final String HEADER_NONCE = "cnonce";

    /**
     * 请求头：签名公钥
     */
    public static final String HEADER_APP_KEY = "cappkey";

    /**
     * 请求头：签名结果
     */
    public static final String HEADER_SIGN = "csign";
}
