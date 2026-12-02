package com.cacch.integration.integration.heart.client.dto;

import java.util.List;

/**
 * IMAP 邮件分批拉取结果
 *
 * @param mails   本批邮件（按 UID 升序）
 * @param maxUid  本批最大 UID，下一批从此 UID 之后续拉；无邮件时等于入参 sinceUid
 * @param hasMore 是否还有剩余邮件
 * @author hongfu_zhou@cacch.com
 */
public record HeartMailBatch(List<HeartMailInfo> mails, long maxUid, boolean hasMore) {
}
