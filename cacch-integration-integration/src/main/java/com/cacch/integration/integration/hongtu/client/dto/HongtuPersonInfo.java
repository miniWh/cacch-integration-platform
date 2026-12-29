package com.cacch.integration.integration.hongtu.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.List;

/**
 * 鸿图（旷视）人员信息
 *
 * <p>字段与鸿图返回 data 对象的同名属性直接映射；人员类别 1 员工、2 访客、3 关注人员；
 * 性别 0 未知、1 男、2 女；时间字段均为毫秒时间戳，按原始值透传不做转换。
 * 鸿图返回的 password 字段不做映射，避免敏感信息外泄。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class HongtuPersonInfo {

    /**
     * 人员 uuid
     */
    private String uuid;

    /**
     * 姓名
     */
    private String name;

    /**
     * 人员类别：1 员工、2 访客、3 关注人员
     */
    private Integer type;

    /**
     * 性别：0 未知、1 男、2 女
     */
    private Integer sex;

    /**
     * 识别照片 url
     */
    private String imageUri;

    /**
     * 员工编码（员工非必填，唯一）
     */
    private String code;

    /**
     * 身份证号
     */
    private String identifyNum;

    /**
     * 拜访起始时间（毫秒时间戳）；访客必填，员工对应入职时间
     */
    private String visitStartTime;

    /**
     * 拜访结束时间（毫秒时间戳）；访客必填，员工对应离职时间
     */
    private String visitEndTime;

    /**
     * 入职时间（毫秒时间戳），员工非必填
     */
    private String entryTime;

    /**
     * 拜访原因，访客非必填
     */
    private String visitReason;

    /**
     * 受访人 uuid，访客必填
     */
    private String visitedUuid;

    /**
     * 受访人姓名，访客必填
     */
    private String visitedName;

    /**
     * 访客类型：1 普通访客、2 VIP，访客必填
     */
    private Integer visitType;

    /**
     * 访客状态：true 有效、false 无效
     */
    private Boolean visitedStatus;

    /**
     * 邮箱
     */
    private String email;

    /**
     * 手机号
     */
    private String phone;

    /**
     * 卡号（员工非必填，唯一）
     */
    private String cardNum;

    /**
     * 卡片生效日期（yyyy-MM-dd）
     */
    private String cardBegin;

    /**
     * 卡片失效日期（yyyy-MM-dd）
     */
    private String cardEnd;

    /**
     * 职位，员工非必填
     */
    private String postion;

    /**
     * 生日（毫秒时间戳），员工非必填
     */
    private String birthday;

    /**
     * 唯一标识（唯一）
     */
    private String uniqueIdentify;

    /**
     * 备注
     */
    private String ext;

    /**
     * 人员所属组列表
     */
    private List<HongtuPersonGroupInfo> groupList;

    /**
     * 身份标签列表
     */
    private List<HongtuPersonTagInfo> tagList;

    /**
     * 访客所属单位，访客非必填
     */
    private String visitFirm;

    /**
     * 组织 uuid
     */
    private String orgUuid;

    /**
     * 组织名称
     */
    private String orgName;

    /**
     * 访客预约状态：10 待审批、20 预约、30 取消预约、40 审批拒绝、50 过期、60 待审批已删除
     */
    private Integer visitStatus;

    /**
     * 头像 url
     */
    private String profilePhotoUri;

    /**
     * 个性签名
     */
    private String autograph;
}
