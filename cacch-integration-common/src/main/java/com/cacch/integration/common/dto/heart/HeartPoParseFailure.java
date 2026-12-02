package com.cacch.integration.common.dto.heart;

/**
 * 单封邮件解析失败明细
 *
 * @param mailId  邮件主键
 * @param mailKey 邮件去重键
 * @param subject 邮件主题
 * @param reason  失败原因
 * @author hongfu_zhou@cacch.com
 */
public record HeartPoParseFailure(Long mailId, String mailKey, String subject, String reason) {
}
