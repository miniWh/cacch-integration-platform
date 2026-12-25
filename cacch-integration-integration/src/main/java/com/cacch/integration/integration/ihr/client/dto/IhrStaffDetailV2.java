package com.cacch.integration.integration.ihr.client.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * IHR 获取员工信息详情 V2 — 员工详情响应 DTO
 *
 * <p>接口：GET {@code /openapi/thirdparty/api/staff/v1/staffs/{staffId}/superiors/detail}。
 * 文档未展开 {@code superiorsInfo}、{@code staffAttachmentList} 子字段（表格父节点标注有误），
 * 为避免字段丢失，二者按原始 JSON 结构承接。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Data
public class IhrStaffDetailV2 {

    /**
     * 员工ID（String UUID）
     */
    private String id;

    /**
     * 公司ID
     */
    private String companyId;

    /**
     * 创建时间
     */
    private String createdDate;

    /**
     * 年龄
     */
    private Integer age;

    /**
     * 生日
     */
    private String birthday;

    /**
     * 血型
     */
    private String bloodType;

    /**
     * 子女姓名
     */
    private String childName;

    /**
     * 工作地点ID
     */
    private String companySiteId;

    /**
     * 工作地点名称
     */
    private String companySiteName;

    /**
     * 合同开始日期
     */
    private String contractBeginDate;

    /**
     * 合同结束日期
     */
    private String contractEndDate;

    /**
     * 合同类型
     */
    private String contractType;

    /**
     * 法人公司ID
     */
    private String corporationId;

    /**
     * 法人公司名称
     */
    private String corporationName;

    /**
     * 国籍
     */
    private String country;

    /**
     * 删除时间
     */
    private String deleteDate;

    /**
     * 部门ID
     */
    private Long departmentId;

    /**
     * 部门名称
     */
    private String departmentName;

    /**
     * 部门全路径名称
     */
    private String fullDepartmentName;

    /**
     * 邮箱
     */
    private String email;

    /**
     * 紧急联系人电话
     */
    private String emergencyContactMobile;

    /**
     * 紧急联系人姓名
     */
    private String emergencyContactName;

    /**
     * 入职日期
     */
    private String enrollInDate;

    /**
     * 司龄（年）
     */
    private Double enrollWorkYears;

    /**
     * 名
     */
    private String firstName;

    /**
     * 最高学历
     */
    private String highestEducation;

    /**
     * 户口地址
     */
    private String hukouAddress;

    /**
     * 户口所在城市编码
     */
    private String hukouCityCode;

    /**
     * 户口所在省份编码
     */
    private String hukouProvinceCode;

    /**
     * 户口类型
     */
    private String hukouType;

    /**
     * 身份证号
     */
    private String idCardNo;

    /**
     * 证件类型
     */
    private String idCardType;

    /**
     * 参加工作年限
     */
    private Double initialWorkYears;

    /**
     * 是否已删除
     */
    private Boolean isDeleted;

    /**
     * 是否试用期
     */
    private Boolean isProbation;

    /**
     * 职务ID
     */
    private String jobTitleId;

    /**
     * 职务名称
     */
    private String jobTitleName;

    /**
     * 姓
     */
    private String lastName;

    /**
     * 最后工作日
     */
    private String lastWorkDay;

    /**
     * 离职日期
     */
    private String leaveDate;

    /**
     * 法定姓名
     */
    private String legalName;

    /**
     * 居住地址
     */
    private String livingAddress;

    /**
     * 居住城市编码
     */
    private String livingCityCode;

    /**
     * 居住省份编码
     */
    private String livingProvinceCode;

    /**
     * 农历生日-日
     */
    private String lunarBirthdayDay;

    /**
     * 农历生日-月
     */
    private String lunarBirthdayMonth;

    /**
     * 农历生日-年
     */
    private String lunarBirthdayYear;

    /**
     * 婚姻状况
     */
    private String marryStatus;

    /**
     * 手机号
     */
    private String mobileNo;

    /**
     * 民族
     */
    private String nationality;

    /**
     * 籍贯
     */
    private String nativePlace;

    /**
     * 籍贯城市编码
     */
    private String nativePlaceCityCode;

    /**
     * 籍贯省份编码
     */
    private String nativePlaceProvinceCode;

    /**
     * 下次阳历生日
     */
    private String nextSolarBirthday;

    /**
     * 昵称
     */
    private String nickName;

    /**
     * 政治面貌
     */
    private String politicalStatus;

    /**
     * 职位ID
     */
    private String positionId;

    /**
     * 职位名称
     */
    private String positionName;

    /**
     * 职级ID
     */
    private String positionLevelId;

    /**
     * 职级名称
     */
    private String positionLevelName;

    /**
     * 转正日期
     */
    private String positiveDate;

    /**
     * 试用期结束日期
     */
    private String probationEndDate;

    /**
     * 试用期时长（月）
     */
    private Integer probationLength;

    /**
     * 试用期状态
     */
    private String probationStatus;

    /**
     * QQ
     */
    private String qqNo;

    /**
     * 离职原因
     */
    private String quitReason;

    /**
     * 离职原因类型
     */
    private String quitReasonType;

    /**
     * 离职提醒人
     */
    private String quitRemindStaff;

    /**
     * 离职类型
     */
    private String quitType;

    /**
     * 复职次数
     */
    private Integer reinstateNumber;

    /**
     * 性别
     */
    private String sex;

    /**
     * 配偶姓名
     */
    private String spouseName;

    /**
     * 员工姓名
     */
    private String staffName;

    /**
     * 英文名
     */
    private String englishName;

    /**
     * 开始工作日期
     */
    private String startWorkingDate;

    /**
     * 员工编号
     */
    private String staffNo;

    /**
     * 员工来源
     */
    private String staffOrigin;

    /**
     * 员工备注
     */
    private String staffRemark;

    /**
     * 员工状态
     */
    private String staffStatus;

    /**
     * 员工类型
     */
    private String staffType;

    /**
     * 微信号
     */
    private String weChatNo;

    /**
     * 工作邮箱
     */
    private String workEmail;

    /**
     * 工作电话
     */
    private String workPhone;

    /**
     * 办公地点
     */
    private String workPlace;

    /**
     * 直属领导信息列表（文档未展开子字段，按原始结构承接）
     */
    private List<Map<String, Object>> superiorsInfo;

    /**
     * 工时制度
     */
    private String workingHoursSystem;

    /**
     * 职级体系ID
     */
    private String gradeSystemId;

    /**
     * 职级体系名称
     */
    private String gradeSystemName;

    /**
     * 有效期开始日期
     */
    private String validityStartDate;

    /**
     * 有效期结束日期
     */
    private String validityEndDate;

    /**
     * 员工头像附件ID
     */
    private String staffImageId;

    /**
     * 身份证正面附件ID
     */
    private String idCardImageId1;

    /**
     * 身份证反面附件ID
     */
    private String idCardImageId2;

    /**
     * 花名册附件列表（文档未展开子字段，按原始结构承接）
     */
    private List<Map<String, Object>> staffAttachmentList;

    /**
     * 显示名
     */
    private String displayName;

    /**
     * 操作时间
     */
    private String operateDate;

    /**
     * 文件ID
     */
    private String fileId;

    /**
     * 文件名
     */
    private String fileName;

    /**
     * 文件类型
     */
    private String fileType;

    /**
     * 来源
     */
    private String source;

    /**
     * 附件名称
     */
    private String attachmentName;

    /**
     * 扩展字段（flexAttributes，key 为字段编码）
     */
    private Map<String, Object> flexAttributes;
}
