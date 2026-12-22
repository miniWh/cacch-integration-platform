package com.cacch.integration.integration.heart.client;

import com.cacch.integration.common.config.heart.HeartProperties;
import com.cacch.integration.common.constant.heart.HeartMailConstants;
import com.cacch.integration.common.constant.heart.HeartMailLogConstants;
import com.cacch.integration.common.exception.BizException;
import com.cacch.integration.common.result.ResultCode;
import com.cacch.integration.common.utils.heart.HeartMailMatchUtils;
import com.cacch.integration.integration.heart.client.dto.HeartMailAttachmentInfo;
import com.cacch.integration.integration.heart.client.dto.HeartMailBatch;
import com.cacch.integration.integration.heart.client.dto.HeartMailInfo;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.UIDFolder;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeUtility;
import jakarta.mail.search.AndTerm;
import jakarta.mail.search.ComparisonTerm;
import jakarta.mail.search.ReceivedDateTerm;
import jakarta.mail.search.SearchTerm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/**
 * Heart 邮件 IMAP 收信客户端
 *
 * <p>负责连接企业邮 IMAP、按时间检索邮件，并按需映射摘要或下载正文与 PDF 附件；
 * 邮件以只读方式打开，不改变已读状态。附件以流式方式写入临时文件（SHA-256 边写边算），
 * 内存占用与附件大小无关。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HeartMailClient {

    private static final String LOG_BIZ = HeartMailLogConstants.LOG_BIZ;

    /**
     * 单封邮件内容下载线程池（守护线程，超时任务滞留时不影响后续邮件）
     */
    private static final ExecutorService CONTENT_DOWNLOAD_EXECUTOR = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "heart-mail-download");
        thread.setDaemon(true);
        return thread;
    });

    /**
     * 看门狗轮询间隔（毫秒）
     */
    private static final long PROGRESS_CHECK_INTERVAL_MS = 500L;

    /**
     * 附件下载读写缓冲区大小（字节）
     */
    private static final int DOWNLOAD_BUFFER_SIZE = 8192;

    private final HeartProperties heartProperties;

    /**
     * 拉取指定时间区间内的邮件摘要
     *
     * @param startTime 开始时间（含）
     * @param endTime   结束时间（含）
     * @return 邮件摘要列表，最多 {@code heart.mail.batch-size} 封
     */
    public List<HeartMailInfo> queryMails(LocalDateTime startTime, LocalDateTime endTime) {
        int batchSize = heartProperties.getMail().getBatchSize() == null
                ? HeartMailConstants.DEFAULT_MAX_PER_ROUND : heartProperties.getMail().getBatchSize();
        return fetchBatch(startTime, endTime, null, batchSize, false).mails();
    }

    /**
     * 按 IMAP UID 拉取单封邮件（含正文与附件），用于失败重试
     *
     * @param uid IMAP 邮件 UID
     * @return 邮件信息，邮件已不存在时返回 {@code null}
     */
    public HeartMailInfo fetchMailByUid(Long uid) {
        if (uid == null) {
            throw new BizException(ResultCode.PARAM_INVALID, "邮件 UID 不能为空");
        }
        MailSession session = connect(heartProperties.getMail());
        try {
            Message message = ((UIDFolder) session.folder()).getMessageByUID(uid);
            if (message == null) {
                return null;
            }
            return downloadWithTimeout(message, uid, (UIDFolder) session.folder());
        } catch (MailContentTimeoutException e) {
            log.error("【{}】按 UID 拉取邮件内容超时, uid={}, 原因={}", LOG_BIZ, uid, e.getMessage());
            throw new BizException(ResultCode.INTEGRATION_ERROR, "按 UID 拉取邮件内容超时: uid=" + uid, e);
        } catch (Exception e) {
            log.error("【{}】按 UID 拉取邮件失败, uid={}, error={}", LOG_BIZ, uid, e.getMessage());
            throw new BizException(ResultCode.INTEGRATION_ERROR, "按 UID 拉取邮件失败: " + e.getMessage(), e);
        } finally {
            closeQuietly(session.folder(), session.store());
        }
    }

    /**
     * 拉取指定时间区间内的一批邮件，并下载正文与 PDF 附件
     *
     * <p>按 IMAP UID 升序分批：仅返回 UID 大于 {@code sinceUid} 的邮件，
     * 单批最多 {@code batchSize} 封；{@code hasMore} 表示时间窗内是否还有剩余邮件。</p>
     *
     * @param startTime 开始时间（含）
     * @param endTime   结束时间（含）
     * @param sinceUid  已处理的最大 UID，为空表示从窗口起点开始
     * @param batchSize 单批最大封数，小于等于 0 时取配置默认值
     * @return 分批拉取结果
     */
    public HeartMailBatch fetchMailBatch(LocalDateTime startTime, LocalDateTime endTime, Long sinceUid, int batchSize) {
        return fetchBatch(startTime, endTime, sinceUid, batchSize, true);
    }

    /**
     * 拉取邮件批次（内部实现）
     *
     * <p>腾讯企业邮对 JavaMail 的 LE 条件（生成 OR BEFORE ... ON ...）解析异常，
     * 上界改用 LT 次日 00:00 表达。</p>
     *
     * @param startTime   开始时间（含）
     * @param endTime     结束时间（含）
     * @param sinceUid    已处理的最大 UID，为空表示不限
     * @param batchSize   单批最大封数
     * @param withContent 是否下载正文与附件
     * @return 分批拉取结果
     */
    private HeartMailBatch fetchBatch(LocalDateTime startTime, LocalDateTime endTime,
                                      Long sinceUid, int batchSize, boolean withContent) {
        HeartProperties.Mail mail = heartProperties.getMail();
        String host = mail.getHost();
        int port = mail.getPort();
        int limit = batchSize <= 0 ? HeartMailConstants.DEFAULT_MAX_PER_ROUND : batchSize;

        MailSession session = connect(mail);
        try {
            LocalDateTime endExclusive = endTime.toLocalDate().plusDays(1).atStartOfDay();
            SearchTerm searchTerm = new AndTerm(
                    new ReceivedDateTerm(ComparisonTerm.GE,
                            Date.from(startTime.atZone(ZoneId.systemDefault()).toInstant())),
                    new ReceivedDateTerm(ComparisonTerm.LT,
                            Date.from(endExclusive.atZone(ZoneId.systemDefault()).toInstant())));
            Message[] messages = session.folder().search(searchTerm);
            UIDFolder uidFolder = (UIDFolder) session.folder();

            List<MessageRef> refs = new ArrayList<>(messages.length);
            for (Message message : messages) {
                long uid;
                try {
                    uid = uidFolder.getUID(message);
                } catch (Exception e) {
                    log.warn("【{}】读取邮件 UID 失败, 已跳过, error={}", LOG_BIZ, e.getMessage());
                    continue;
                }
                if (sinceUid == null || uid > sinceUid) {
                    refs.add(new MessageRef(message, uid));
                }
            }
            refs.sort(Comparator.comparingLong(MessageRef::uid));
            int count = Math.min(refs.size(), limit);
            boolean hasMore = refs.size() > count;
            long maxUid = sinceUid == null ? 0L : sinceUid;
            log.info("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                    "IMAP 连接成功, host=" + host + ", port=" + port
                            + ", startTime=" + startTime + ", endTime=" + endTime
                            + ", 命中邮件=" + messages.length + ", 待处理=" + refs.size()
                            + ", 本批=" + count + ", sinceUid=" + sinceUid
                            + ", 是否还有剩余=" + hasMore + ", 下载内容=" + withContent));

            List<HeartMailInfo> result = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                MessageRef ref = refs.get(i);
                maxUid = Math.max(maxUid, ref.uid());
                long mailBegin = System.currentTimeMillis();
                try {
                    // 每次按 UID 重取，超时重连后旧 Message 已失效
                    UIDFolder currentFolder = (UIDFolder) session.folder();
                    Message message = currentFolder.getMessageByUID(ref.uid());
                    if (message == null) {
                        log.warn("【{}】邮件已不存在, uid={}, 已跳过", LOG_BIZ, ref.uid());
                        continue;
                    }
                    HeartMailInfo info = withContent ? downloadWithTimeout(message, ref.uid(), currentFolder) : toSummaryInfo(message, currentFolder);
                    result.add(info);
                    if (withContent) {
                        log.info("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                                "邮件内容下载完成, uid=" + ref.uid() + ", 主题=" + info.getSubject()
                                        + ", 附件数=" + info.getAttachments().size()
                                        + ", 附件字节=" + info.getAttachments().stream()
                                        .mapToLong(HeartMailAttachmentInfo::getSize).sum()
                                        + ", 耗时=" + (System.currentTimeMillis() - mailBegin) + "ms"));
                    }
                } catch (MailContentTimeoutException e) {
                    // 看门狗超时：断开连接打断阻塞读，重连后继续处理本批剩余邮件
                    HeartMailInfo partial = e.getPartialInfo();
                    if (partial != null) {
                        log.error("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                                "附件下载超时, uid=" + ref.uid() + ", 已完成附件="
                                        + partial.getAttachments().size() + "/" + partial.getAttachmentNames().size()
                                        + ", 已保留附件入库, 原因=" + e.getMessage()
                                        + ", 已断开连接, 重连后继续处理本批剩余邮件"));
                        result.add(partial);
                    } else {
                        log.error("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                                "单封邮件内容下载超时, uid=" + ref.uid() + ", 原因=" + e.getMessage()
                                        + ", 已断开连接, 重连后继续处理本批剩余邮件"));
                        result.add(buildFailedInfo(ref.uid(), "内容下载超时: " + e.getMessage()));
                    }
                    closeQuietly(session.folder(), session.store());
                    session = connect(mail);
                } catch (Exception e) {
                    if (!withContent) {
                        throw e;
                    }
                    log.error("【{}】邮件解析失败, uid={}, error={}", LOG_BIZ, ref.uid(), e.getMessage());
                    result.add(buildFailedInfo(ref.uid(), "邮件解析失败: " + e.getMessage()));
                }
            }
            return new HeartMailBatch(result, maxUid, hasMore);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.error("【{}】IMAP 拉取邮件失败, host={}, port={}, error={}", LOG_BIZ, host, port, e.getMessage());
            throw new BizException(ResultCode.INTEGRATION_ERROR, "IMAP 拉取邮件失败: " + e.getMessage(), e);
        } finally {
            closeQuietly(session.folder(), session.store());
        }
    }

    /**
     * 建立 IMAP 连接并只读打开收件箱
     *
     * @param mail 邮件配置
     * @return 已打开的会话
     */
    private MailSession connect(HeartProperties.Mail mail) {
        String host = mail.getHost();
        int port = mail.getPort();
        String folderName = StringUtils.hasText(mail.getFolder())
                ? mail.getFolder() : HeartMailConstants.DEFAULT_FOLDER;

        Properties properties = new Properties();
        properties.put("mail.store.protocol", HeartMailConstants.IMAP_PROTOCOL);
        properties.put("mail.imaps.ssl.enable", String.valueOf(Boolean.TRUE.equals(mail.getSsl())));
        properties.put("mail.imaps.connectiontimeout", String.valueOf(HeartMailConstants.CONNECTION_TIMEOUT_MS));
        properties.put("mail.imaps.timeout", String.valueOf(HeartMailConstants.READ_TIMEOUT_MS));

        Store store = null;
        Folder folder = null;
        try {
            Session session = Session.getInstance(properties);
            store = session.getStore(HeartMailConstants.IMAP_PROTOCOL);
            store.connect(host, port, mail.getUsername(), mail.getPassword());
            folder = store.getFolder(folderName);
            folder.open(Folder.READ_ONLY);
            return new MailSession(store, folder);
        } catch (Exception e) {
            closeQuietly(folder, store);
            log.error("【{}】IMAP 连接失败, host={}, port={}, error={}",
                    LOG_BIZ, host, port, e.getMessage());
            throw new BizException(ResultCode.INTEGRATION_ERROR, "IMAP 连接失败: " + e.getMessage(), e);
        }
    }

    /**
     * 邮件 → 摘要信息（不下载正文与附件）
     *
     * @param message   邮件
     * @param uidFolder UID 文件夹
     * @return 邮件摘要信息
     * @throws Exception 邮件基础信息读取异常
     */
    private HeartMailInfo toSummaryInfo(Message message, UIDFolder uidFolder) throws Exception {
        HeartMailInfo info = buildBaseInfo(message, uidFolder);
        List<String> attachmentNames = new ArrayList<>();
        info.setAttachmentNames(attachmentNames);
        collectAttachmentNames(message, attachmentNames);
        return info;
    }

    /**
     * 读取邮件基础字段（UID、Message-ID、主题、发件人、收件时间）
     *
     * @param message   邮件
     * @param uidFolder UID 文件夹
     * @return 邮件基础信息
     * @throws Exception 读取异常
     */
    private HeartMailInfo buildBaseInfo(Message message, UIDFolder uidFolder) throws Exception {
        HeartMailInfo info = new HeartMailInfo();
        info.setUid(uidFolder.getUID(message));
        String[] messageIds = message.getHeader("Message-ID");
        info.setMessageId(messageIds == null || messageIds.length == 0 ? null : messageIds[0]);
        info.setSubject(decodeText(message.getSubject()));
        info.setFrom(resolveFrom(message));

        Date receivedDate = message.getReceivedDate() != null
                ? message.getReceivedDate() : message.getSentDate();
        if (receivedDate != null) {
            info.setReceivedAt(LocalDateTime.ofInstant(receivedDate.toInstant(), ZoneId.systemDefault()));
        }
        return info;
    }

    /**
     * 在动态预算与看门狗内下载单封邮件正文与附件
     *
     * <p>大附件慢速回包时 IMAP 读超时不会触发，只能由另一线程关闭连接打断阻塞读；
     * 因此内容下载放到守护线程池执行，主线程按「单附件连续无进展」与「单封总预算」双重看门狗取消任务。</p>
     *
     * <p>分两阶段：先只取正文判定是否 PO 邮件，命中后再下载 PDF 附件，
     * 避免为非 PO 邮件（如通知类邮件）下载大附件。</p>
     *
     * @param message   邮件
     * @param uid       邮件 UID
     * @param uidFolder UID 文件夹
     * @return 带正文与附件的邮件信息，内容异常时仅带失败原因
     * @throws MailContentTimeoutException 附件卡死或单封总预算耗尽
     * @throws Exception                   基础信息读取异常
     */
    private HeartMailInfo downloadWithTimeout(Message message, Long uid, UIDFolder uidFolder) throws Exception {
        HeartMailInfo info = buildBaseInfo(message, uidFolder);
        List<String> attachmentNames = new ArrayList<>();
        collectAttachmentNames(message, attachmentNames);
        info.setAttachmentNames(attachmentNames);
        info.setAttachments(new ArrayList<>());

        long budget = contentBudget(attachmentNames.size());
        long deadline = System.currentTimeMillis() + budget;
        ContentHolder textHolder = new ContentHolder(uid, attachmentNames.size());
        // 阶段一：只收集正文与附件名，不下载附件体
        if (runWithTimeout(() -> collectContent(message, textHolder, false),
                textHolder, info, deadline, budget, null)) {
            return info;
        }
        info.setBodyText(textHolder.plain.isEmpty() ? null : textHolder.plain.toString());
        info.setBodyHtml(textHolder.html.isEmpty() ? null : textHolder.html.toString());
        if (!HeartMailMatchUtils.isPoMail(info.getFrom(), info.getSubject(),
                info.getBodyText(), info.getBodyHtml())) {
            log.info("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                    "非 PO 邮件, 跳过附件下载, uid=" + uid + ", 主题=" + info.getSubject()
                            + ", 附件数=" + attachmentNames.size()));
            return info;
        }
        // 阶段二：命中 PO 邮件后下载 PDF 附件，超时时已完成附件随 info 保留入库
        ContentHolder attachmentHolder = new ContentHolder(uid, attachmentNames.size());
        info.setAttachments(attachmentHolder.attachments);
        runWithTimeout(() -> collectContent(message, attachmentHolder, true),
                attachmentHolder, info, deadline, budget, info);
        return info;
    }

    /**
     * 计算单封邮件内容下载预算
     *
     * <p>基础预算 + 每附件预算 × 附件数，并以 {@link HeartMailConstants#CONTENT_MAX_TIMEOUT_MS} 封顶。</p>
     *
     * @param attachmentCount 附件数
     * @return 单封下载预算（毫秒）
     */
    private long contentBudget(int attachmentCount) {
        long budget = HeartMailConstants.CONTENT_BASE_TIMEOUT_MS
                + HeartMailConstants.CONTENT_PER_ATTACHMENT_TIMEOUT_MS * Math.max(attachmentCount, 0);
        return Math.min(budget, HeartMailConstants.CONTENT_MAX_TIMEOUT_MS);
    }

    /**
     * 在看门狗约束下执行内容收集
     *
     * <p>每 {@link #PROGRESS_CHECK_INTERVAL_MS} 检查一次：内容连续无进展达到
     * {@link HeartMailConstants#ATTACHMENT_IDLE_TIMEOUT_MS} 或单封总预算耗尽即取消任务并抛超时；
     * 工作线程内不做临时文件清理，保证超时后已下载附件仍可入库。</p>
     *
     * @param task        内容收集任务
     * @param holder      内容容器
     * @param info        邮件信息容器（异常时写入失败原因）
     * @param deadline    单封下载截止时间戳
     * @param budget      单封下载预算（毫秒），用于日志定位
     * @param partialInfo 超时时保留的邮件信息，为空表示不保留（正文阶段）
     * @return {@code true} 收集失败且已写入 {@code fetchError}；{@code false} 收集成功
     * @throws MailContentTimeoutException 内容卡死或总预算耗尽
     */
    private boolean runWithTimeout(ContentTask task, ContentHolder holder, HeartMailInfo info,
                                   long deadline, long budget, HeartMailInfo partialInfo) {
        Future<?> future = CONTENT_DOWNLOAD_EXECUTOR.submit(() -> {
            task.run();
            return null;
        });
        while (true) {
            try {
                future.get(PROGRESS_CHECK_INTERVAL_MS, TimeUnit.MILLISECONDS);
                return false;
            } catch (TimeoutException e) {
                long idle = holder.idleMillis();
                if (idle >= HeartMailConstants.ATTACHMENT_IDLE_TIMEOUT_MS) {
                    future.cancel(true);
                    String current = holder.currentAttachment() == null
                            ? "正文" : "当前附件=" + holder.currentAttachment();
                    throw new MailContentTimeoutException("内容下载卡死, uid=" + info.getUid()
                            + ", " + current + ", 已停顿=" + idle + "ms", e, partialInfo);
                }
                if (System.currentTimeMillis() >= deadline) {
                    future.cancel(true);
                    throw new MailContentTimeoutException("单封邮件内容下载超出预算, uid=" + info.getUid()
                            + ", 预算=" + budget + "ms", e, partialInfo);
                }
            } catch (ExecutionException e) {
                // 该封邮件内容不完整：清理临时文件并记失败原因，交由重试
                holder.cleanupTemps(this::deleteQuietly);
                Throwable cause = e.getCause() == null ? e : e.getCause();
                info.setFetchError("正文/附件拉取失败: " + cause.getMessage());
                log.warn("【{}】正文/附件拉取失败, uid={}, error={}", LOG_BIZ, info.getUid(), cause.getMessage());
                return true;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new MailContentTimeoutException("单封邮件内容下载被中断, uid=" + info.getUid(), e, partialInfo);
            }
        }
    }

    /**
     * 构造失败邮件信息（仅保留 UID 与失败原因）
     *
     * @param uid    邮件 UID
     * @param reason 失败原因
     * @return 带失败原因的邮件信息
     */
    private HeartMailInfo buildFailedInfo(Long uid, String reason) {
        HeartMailInfo info = new HeartMailInfo();
        info.setUid(uid);
        info.setFetchError(reason);
        return info;
    }

    /**
     * 解析发件人地址
     *
     * @param message 邮件
     * @return 发件人地址，缺失返回 null
     * @throws Exception 读取异常
     */
    private String resolveFrom(Message message) throws Exception {
        if (message.getFrom() == null || message.getFrom().length == 0) {
            return null;
        }
        if (message.getFrom()[0] instanceof InternetAddress address) {
            return address.getAddress();
        }
        return decodeText(message.getFrom()[0].toString());
    }

    /**
     * 递归收集附件文件名（不下载内容）
     *
     * @param part  邮件/邮件体
     * @param names 附件名容器
     * @throws Exception 读取异常
     */
    private void collectAttachmentNames(Part part, List<String> names) throws Exception {
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            for (int i = 0; i < multipart.getCount(); i++) {
                collectAttachmentNames(multipart.getBodyPart(i), names);
            }
            return;
        }
        String fileName = part.getFileName();
        if (StringUtils.hasText(fileName)) {
            names.add(decodeText(fileName));
        }
    }

    /**
     * 递归提取正文与 PDF 附件
     *
     * <p>正文按 {@code text/plain}、{@code text/html} 分别收集并限长截断；
     * PDF 附件流式写入临时文件，非 PDF 附件仅记录文件名。</p>
     *
     * @param part               邮件/邮件体
     * @param holder             内容容器
     * @param includeAttachments 是否下载附件体（{@code false} 时仅取正文，用于 PO 判定）
     * @throws Exception 读取/下载异常
     */
    private void collectContent(Part part, ContentHolder holder, boolean includeAttachments) throws Exception {
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            for (int i = 0; i < multipart.getCount(); i++) {
                collectContent(multipart.getBodyPart(i), holder, includeAttachments);
            }
            return;
        }
        String fileName = part.getFileName();
        if (StringUtils.hasText(fileName)) {
            if (!includeAttachments) {
                return;
            }
            String decodedName = decodeText(fileName);
            if (isPdf(part, decodedName)) {
                int seq = ++holder.pdfSeq;
                long declaredSize = part.getSize();
                long begin = System.currentTimeMillis();
                log.info("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                        "开始下载附件, uid=" + holder.uid + ", 第 " + seq + "/" + holder.totalAttachments
                                + " 个, 文件名=" + decodedName + ", 声明字节=" + declaredSize));
                HeartMailAttachmentInfo attachment = downloadPdf(part, decodedName, holder);
                holder.attachments.add(attachment);
                holder.tempFiles.add(Path.of(attachment.getTempFilePath()));
                log.info("【{}】{}", LOG_BIZ, HeartMailLogConstants.buildAction(
                        "附件下载完成, uid=" + holder.uid + ", 第 " + seq + "/" + holder.totalAttachments
                                + " 个, 文件名=" + decodedName + ", 实际字节=" + attachment.getSize()
                                + ", 耗时=" + (System.currentTimeMillis() - begin) + "ms"));
            }
            return;
        }
        if (part.isMimeType("text/plain")) {
            appendCapped(holder.plain, String.valueOf(part.getContent()));
        } else if (part.isMimeType("text/html")) {
            appendCapped(holder.html, String.valueOf(part.getContent()));
        }
    }

    /**
     * 流式下载 PDF 附件至临时文件，同时计算 SHA-256
     *
     * <p>按块写入并在每块后上报进度，供看门狗区分「慢速推进」与「真卡死」。</p>
     *
     * @param part     附件体
     * @param fileName 附件文件名
     * @param holder   内容容器（用于上报下载进展）
     * @return 附件信息（含临时文件路径）
     * @throws Exception 下载异常
     */
    private HeartMailAttachmentInfo downloadPdf(Part part, String fileName, ContentHolder holder) throws Exception {
        Path temp = Files.createTempFile("heart-mail-", ".pdf");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try {
            holder.touch(fileName);
            try (InputStream in = part.getInputStream(); OutputStream out = Files.newOutputStream(temp)) {
                byte[] buffer = new byte[DOWNLOAD_BUFFER_SIZE];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    digest.update(buffer, 0, read);
                    holder.touch(fileName);
                }
            }
            HeartMailAttachmentInfo attachment = new HeartMailAttachmentInfo();
            attachment.setName(fileName);
            attachment.setSize(Files.size(temp));
            attachment.setSha256(HexFormat.of().formatHex(digest.digest()));
            attachment.setTempFilePath(temp.toAbsolutePath().toString());
            return attachment;
        } catch (Exception e) {
            // 半成品临时文件不保留，避免残留
            deleteQuietly(temp);
            throw e;
        }
    }

    /**
     * 判断是否为 PDF 附件
     *
     * @param part     附件体
     * @param fileName 解码后文件名
     * @return 是否 PDF
     * @throws Exception 类型读取异常
     */
    private boolean isPdf(Part part, String fileName) throws Exception {
        return part.isMimeType("application/pdf") || fileName.toLowerCase().endsWith(".pdf");
    }

    /**
     * 追加正文并按上限截断
     *
     * @param builder 正文容器
     * @param text    待追加文本
     */
    private void appendCapped(StringBuilder builder, String text) {
        if (!StringUtils.hasText(text) || builder.length() >= HeartMailConstants.MAX_BODY_CHARS) {
            return;
        }
        int remain = HeartMailConstants.MAX_BODY_CHARS - builder.length();
        builder.append(text.length() <= remain ? text : text.substring(0, remain));
    }

    /**
     * 删除临时文件（忽略异常）
     *
     * @param path 临时文件路径
     */
    private void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (Exception e) {
            log.warn("【{}】删除临时文件失败, path={}, error={}", LOG_BIZ, path, e.getMessage());
        }
    }

    /**
     * 解码邮件头编码（如 =?UTF-8?B?...?=）
     *
     * @param text 原始文本
     * @return 解码后文本
     * @throws Exception 解码异常
     */
    private String decodeText(String text) throws Exception {
        return text == null ? null : MimeUtility.decodeText(text);
    }

    /**
     * 静默关闭文件夹与连接
     *
     * @param folder 邮件文件夹
     * @param store  邮件连接
     */
    private void closeQuietly(Folder folder, Store store) {
        if (folder != null && folder.isOpen()) {
            try {
                // 只读打开，expunge 传 false 避免任何写操作
                folder.close(false);
            } catch (Exception e) {
                log.warn("【{}】关闭邮件文件夹失败, error={}", LOG_BIZ, e.getMessage());
            }
        }
        if (store != null && store.isConnected()) {
            try {
                store.close();
            } catch (Exception e) {
                log.warn("【{}】关闭邮件连接失败, error={}", LOG_BIZ, e.getMessage());
            }
        }
    }

    /**
     * 已打开的邮件会话
     *
     * @param store  IMAP 连接
     * @param folder 邮件文件夹
     */
    private record MailSession(Store store, Folder folder) {
    }

    /**
     * 单封邮件内容容器
     *
     * <p>容器本身由下载线程独占；进度字段由下载线程写入、看门狗线程读取。</p>
     */
    private static final class ContentHolder {

        /**
         * 邮件 UID
         */
        private final Long uid;

        /**
         * 附件总数（用于进度日志）
         */
        private final int totalAttachments;

        /**
         * 已下载附件
         */
        private final List<HeartMailAttachmentInfo> attachments = new ArrayList<>();

        /**
         * 已下载临时文件
         */
        private final List<Path> tempFiles = new ArrayList<>();

        /**
         * 纯文本正文
         */
        private final StringBuilder plain = new StringBuilder();

        /**
         * HTML 正文
         */
        private final StringBuilder html = new StringBuilder();

        /**
         * PDF 附件序号
         */
        private int pdfSeq;

        /**
         * 最近一次下载进展时间戳（毫秒）
         */
        private volatile long lastProgressAt = System.currentTimeMillis();

        /**
         * 当前下载中的附件名，正文阶段为空
         */
        private volatile String currentAttachment;

        private ContentHolder(Long uid, int totalAttachments) {
            this.uid = uid;
            this.totalAttachments = totalAttachments;
        }

        /**
         * 上报下载进展，供看门狗判断是否卡死
         *
         * @param fileName 当前附件名，正文阶段传 null
         */
        private void touch(String fileName) {
            this.currentAttachment = fileName;
            this.lastProgressAt = System.currentTimeMillis();
        }

        /**
         * 距最近一次下载进展的停顿毫秒数
         *
         * @return 停顿毫秒数
         */
        private long idleMillis() {
            return System.currentTimeMillis() - lastProgressAt;
        }

        /**
         * 当前下载中的附件名
         *
         * @return 附件名，正文阶段返回 null
         */
        private String currentAttachment() {
            return currentAttachment;
        }

        /**
         * 清理已下载临时文件
         *
         * @param deleter 删除器
         */
        private void cleanupTemps(Consumer<Path> deleter) {
            tempFiles.forEach(deleter);
            tempFiles.clear();
        }
    }

    /**
     * 单封邮件内容下载超时（用于触发断开重连）
     */
    private static final class MailContentTimeoutException extends RuntimeException {

        /**
         * 超时时需保留入库的邮件信息（含已下载附件），正文阶段超时为空
         */
        private final transient HeartMailInfo partialInfo;

        private MailContentTimeoutException(String message, Throwable cause, HeartMailInfo partialInfo) {
            super(message, cause);
            this.partialInfo = partialInfo;
        }

        private HeartMailInfo getPartialInfo() {
            return partialInfo;
        }
    }

    /**
     * 在工作线程执行的内容收集任务
     */
    @FunctionalInterface
    private interface ContentTask {

        /**
         * 执行内容收集
         *
         * @throws Exception 读取/下载异常
         */
        void run() throws Exception;
    }

    /**
     * 邮件与 UID 引用，用于按 UID 升序分批
     *
     * @param message 邮件
     * @param uid     IMAP UID
     */
    private record MessageRef(Message message, long uid) {
    }
}
