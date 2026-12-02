package com.cacch.integration.integration.fileserver.client;

import com.cacch.integration.common.config.fileserver.FileServerProperties;
import com.cacch.integration.integration.oa.client.OaClient;
import com.cacch.integration.integration.oa.client.dto.OaFileDownloadResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * 公司内部文件服务器上传客户端（REQ-OA-003 / D12）
 *
 * <p>实现方式（NFS 挂载）：经 {@link OaClient#downloadAttachmentFile(String, String)}
 * 以 OA 统一鉴权下载附件文件流 → 保存至 NFS 挂载目录
 * （{@code file-server.mount-path}/{@code file-server.sub-dir}/{yyyyMMdd}/{fileId}/）→
 * 以「{@code file-server.url-prefix} + 基于 {@code file-server.mount-path} 的访问路径」拼接可访问 URL 返回。</p>
 *
 * <p>URL 路径只由配置的挂载路径与业务子目录拼出，不含本地文件系统盘符 / 绝对路径，
 * 保证 Windows 与 Linux 生成的 URL 完全一致；回读时再按配置的挂载路径还原本地路径。</p>
 *
 * <p>落盘文件名以 OA 下载接口返回的文件名（Content-Disposition）为准，
 * 缺失时回退调用方传入的 OA 附件元数据文件名；每个附件独立 fileId 子目录，杜绝同名覆盖。
 * 文件写入为覆盖写，同一附件重试落盘幂等。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FileServerUploadClient {

    private static final String BIZ = "文件服务器";

    private static final DateTimeFormatter DATE_DIR_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");

    /**
     * 文件名非法字符（Windows/Linux 通吃的路径分隔符与保留符）
     */
    private static final String FILE_NAME_ILLEGAL_CHARS = "[\\\\/:*?\"<>|\\r\\n]";

    /**
     * URL 路径分隔符
     */
    private static final String URL_SEPARATOR = "/";

    private final FileServerProperties fileServerProperties;
    private final OaClient oaClient;

    /**
     * 下载 OA 附件并保存至挂载目录，返回可访问 URL
     *
     * <p>链路：OA 统一鉴权下载（token 由 Manager 编排注入）→ 落盘
     * {@code {mount-path}/{sub-dir}/{yyyyMMdd}/{fileId}/{fileName}} → 拼 URL 前缀返回。</p>
     *
     * @param token            OA Rest Token（{@code IOaTokenService.getToken} 获取，禁止写入日志）
     * @param fallbackFileName OA 附件元数据文件名（ctp_attachment.FILENAME），下载响应未携带
     *                         文件名时的回退值，可空
     * @param fileId           附件文件标识（OA ctp_attachment.FILE_URL，下载接口的 fileId），不可为空
     * @return 附件可访问 URL（url-prefix + 基于 mount-path 的访问路径）
     * @throws RestClientException   OA 附件下载失败（网络、HTTP 非 2xx、响应为空或为 JSON 报文）时抛出
     * @throws IllegalStateException 挂载目录未配置或落盘失败（目录创建 / 文件写入 IO 异常）时抛出
     */
    public String upload(String token, String fallbackFileName, String fileId) {
        if (!StringUtils.hasText(fileId)) {
            log.info("【{}】上传终止, reason=附件文件标识为空", BIZ);
            throw new IllegalStateException("文件服务器上传失败：附件文件标识为空");
        }
        // 1. OA 统一鉴权下载附件文件流（文件名以 OA 下载文件名为准，缺失时回退元数据文件名）
        OaFileDownloadResult download = oaClient.downloadAttachmentFile(token, fileId.trim());
        String fileName = resolveFileName(download.fileName(), fallbackFileName, fileId);

        // 2. 落盘：{mount-path}/{sub-dir}/{yyyyMMdd}/{fileId}/{fileName}
        String urlPath = saveToMountDir(fileId, fileName, download.content());

        // 3. 拼 URL：url-prefix + 基于 mount-path 的访问路径
        String url = fileServerProperties.getUrlPrefix() + urlPath;
        log.info("【{}】上传完成, fileId={}, fileName={}, path={}, url={}",
                BIZ, fileId, fileName, urlPath, url);
        return url;
    }

    /**
     * 保存本地文件内容至挂载目录，返回 URL 编码后的可访问地址
     *
     * <p>用于本系统自有文件（如 Heart PO 附件）落盘；文件名保留调用方传入值
     * （仅清洗路径非法字符），URL 按路径分段 UTF-8 编码，避免中文 / 空格导致访问异常。</p>
     *
     * @param content  文件内容，不可为空
     * @param fileName 落盘文件名（含扩展名），不可为空
     * @param fileId   文件标识（唯一，独立子目录防同名覆盖），不可为空
     * @return 附件可访问 URL（url-prefix + 编码后的基于 mount-path 的访问路径）
     * @throws IllegalStateException 文件标识 / 文件名为空、挂载目录未配置或落盘失败时抛出
     */
    public String uploadFile(byte[] content, String fileName, String fileId) {
        if (!StringUtils.hasText(fileId)) {
            log.info("【{}】上传终止, reason=文件标识为空", BIZ);
            throw new IllegalStateException("文件服务器上传失败：文件标识为空");
        }
        if (!StringUtils.hasText(fileName)) {
            log.info("【{}】上传终止, reason=文件名为空, fileId={}", BIZ, fileId);
            throw new IllegalStateException("文件服务器上传失败：文件名为空, fileId=" + fileId);
        }
        String sanitized = fileName.trim().replaceAll(FILE_NAME_ILLEGAL_CHARS, "_");
        String urlPath = saveToMountDir(fileId, sanitized, content);
        String url = fileServerProperties.getUrlPrefix() + encodeUrlPath(urlPath);
        log.info("【{}】落盘完成, fileId={}, fileName={}, path={}, url={}",
                BIZ, fileId, sanitized, urlPath, url);
        return url;
    }

    /**
     * 将本地临时文件流式复制至挂载目录，返回 URL 编码后的可访问地址
     *
     * <p>用于大文件（如邮件 PDF 附件）落盘：{@link Files#(Path, Path, java.nio.file.CopyOption)}
     * 直接搬运，内存占用与文件大小无关；文件为覆盖写，重试幂等。</p>
     *
     * @param source   本地源文件，不可为空
     * @param fileName 落盘文件名（含扩展名），不可为空
     * @param fileId   文件标识（唯一，独立子目录防同名覆盖），不可为空
     * @return 附件可访问 URL（url-prefix + 编码后的基于 mount-path 的访问路径）
     * @throws IllegalStateException 源文件为空、文件标识 / 文件名为空、挂载目录未配置或落盘失败时抛出
     */
    public String uploadFile(Path source, String fileName, String fileId) {
        if (source == null) {
            log.info("【{}】上传终止, reason=源文件为空, fileId={}", BIZ, fileId);
            throw new IllegalStateException("文件服务器上传失败：源文件为空, fileId=" + fileId);
        }
        if (!StringUtils.hasText(fileId)) {
            log.info("【{}】上传终止, reason=文件标识为空", BIZ);
            throw new IllegalStateException("文件服务器上传失败：文件标识为空");
        }
        if (!StringUtils.hasText(fileName)) {
            log.info("【{}】上传终止, reason=文件名为空, fileId={}", BIZ, fileId);
            throw new IllegalStateException("文件服务器上传失败：文件名为空, fileId=" + fileId);
        }
        String sanitized = fileName.trim().replaceAll(FILE_NAME_ILLEGAL_CHARS, "_");
        String urlPath = saveToMountDir(fileId, sanitized, source);
        String url = fileServerProperties.getUrlPrefix() + encodeUrlPath(urlPath);
        log.info("【{}】流式落盘完成, fileId={}, fileName={}, path={}, url={}",
                BIZ, fileId, sanitized, urlPath, url);
        return url;
    }

    /**
     * 按可访问 URL 回读附件文件内容
     *
     * <p>与 {@link #uploadFile(byte[], String, String)} / {@link #uploadFile(Path, String, String)}
     * 的 {@link #encodeUrlPath(String)} 编码逻辑对称：去配置前缀后按 {@code /} 分段做
     * UTF-8 URL 解码，再按配置的 mount-path 映射为本地路径读取文件，避免中文 / 空格导致回读失败。</p>
     *
     * @param url 附件可访问 URL（{@code url-prefix + 编码后的访问路径}）
     * @return 文件字节内容
     * @throws IllegalStateException URL 为空、未配置 URL 前缀、URL 与前缀不匹配、
     *                               文件不存在或不可读、读取失败时抛出
     */
    public byte[] readFile(String url) {
        if (!StringUtils.hasText(url)) {
            log.info("【{}】读取终止, reason=附件 URL 为空", BIZ);
            throw new IllegalStateException("文件服务器读取失败：附件 URL 为空");
        }
        String urlPrefix = fileServerProperties.getUrlPrefix();
        if (!StringUtils.hasText(urlPrefix)) {
            log.info("【{}】读取终止, reason=未配置 URL 前缀(file-server.url-prefix)", BIZ);
            throw new IllegalStateException("文件服务器读取失败：未配置 URL 前缀(file-server.url-prefix)");
        }
        if (!url.startsWith(urlPrefix)) {
            log.info("【{}】读取终止, reason=附件 URL 与配置前缀不匹配, url={}", BIZ, url);
            throw new IllegalStateException("文件服务器读取失败：附件 URL 与配置前缀不匹配, url=" + url);
        }
        String relative = url.substring(urlPrefix.length());
        String decoded = Arrays.stream(relative.split("/"))
                .map(segment -> URLDecoder.decode(segment, StandardCharsets.UTF_8))
                .collect(Collectors.joining("/"));
        log.info("【{}】读取, 完整地址={}", BIZ, decoded);
        Path path = resolveLocalPath(decoded);
        if (!Files.isReadable(path)) {
            log.info("【{}】读取终止, reason=附件文件不存在或不可读, path={}", BIZ, path);
            throw new IllegalStateException("附件文件不存在或不可读: " + path);
        }
        try {
            byte[] bytes = Files.readAllBytes(path);
            log.info("【{}】附件读取完成, path={}, size={}", BIZ, path, bytes.length);
            return bytes;
        } catch (IOException e) {
            log.error("【{}】附件读取失败, path={}", BIZ, path, e);
            throw new IllegalStateException("附件读取失败: " + path, e);
        }
    }

    /**
     * 解析落盘文件名：优先 OA 下载接口返回的文件名，缺失时回退附件元数据文件名
     *
     * @param downloadedName   下载响应 Content-Disposition 文件名，可空
     * @param fallbackFileName OA 附件元数据文件名，可空
     * @param fileId           附件文件标识，用于日志
     * @return 清洗非法字符后的落盘文件名，不为空
     * @throws IllegalStateException 下载文件名与元数据文件名均为空时抛出
     */
    private String resolveFileName(String downloadedName, String fallbackFileName, String fileId) {
        String raw = StringUtils.hasText(downloadedName) ? downloadedName.trim() : fallbackFileName;
        if (!StringUtils.hasText(raw)) {
            log.info("【{}】上传终止, reason=下载文件名与元数据文件名均为空, fileId={}", BIZ, fileId);
            throw new IllegalStateException("文件服务器上传失败：附件文件名为空, fileId=" + fileId);
        }
        String sanitized = raw.replaceAll(FILE_NAME_ILLEGAL_CHARS, "_");
        log.info("【{}】落盘文件名解析, fileId={}, downloadedName={}, resolved={}",
                BIZ, fileId, downloadedName, sanitized);
        return sanitized;
    }

    /**
     * 保存文件至 NFS 挂载目录
     *
     * <p>目录结构 {@code {mount-path}/{sub-dir}/{yyyyMMdd}/{fileId}/{fileName}}；
     * 文件为覆盖写，同一附件重试落盘幂等；失败时抛 IllegalStateException 走重试。</p>
     *
     * @param fileId   附件文件标识（唯一，独立子目录防同名覆盖）
     * @param fileName 落盘文件名（已清洗非法字符）
     * @param content  文件内容，不为 null
     * @return 基于 mount-path 的访问路径（以 / 开头，不含本地盘符）
     * @throws IllegalStateException 挂载目录未配置或目录创建 / 文件写入失败时抛出
     */
    private String saveToMountDir(String fileId, String fileName, byte[] content) {
        Path dir = resolveMountDir(fileId);
        Path target = dir.resolve(fileName);
        try {
            Files.createDirectories(dir);
            Files.write(target, content);
            return buildUrlPath(fileId, fileName);
        } catch (IOException e) {
            log.error("【{}】落盘失败, fileId={}, target={}", BIZ, fileId, target, e);
            throw new IllegalStateException("文件服务器落盘失败: " + target + ", reason=" + e.getMessage(), e);
        }
    }

    /**
     * 流式复制本地文件至 NFS 挂载目录
     *
     * @param fileId   附件文件标识（唯一，独立子目录防同名覆盖）
     * @param fileName 落盘文件名（已清洗非法字符）
     * @param source   本地源文件
     * @return 基于 mount-path 的访问路径（以 / 开头，不含本地盘符）
     * @throws IllegalStateException 挂载目录未配置或目录创建 / 文件复制失败时抛出
     */
    private String saveToMountDir(String fileId, String fileName, Path source) {
        Path dir = resolveMountDir(fileId);
        Path target = dir.resolve(fileName);
        try {
            Files.createDirectories(dir);
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            return buildUrlPath(fileId, fileName);
        } catch (IOException e) {
            log.error("【{}】流式落盘失败, fileId={}, source={}, target={}", BIZ, fileId, source, target, e);
            throw new IllegalStateException("文件服务器落盘失败: " + target + ", reason=" + e.getMessage(), e);
        }
    }

    /**
     * 解析落盘目录：{mount-path}/{sub-dir}/{yyyyMMdd}/{fileId}
     *
     * @param fileId 文件标识
     * @return 落盘目录
     * @throws IllegalStateException 未配置挂载目录时抛出
     */
    private Path resolveMountDir(String fileId) {
        if (!StringUtils.hasText(fileServerProperties.getMountPath())) {
            log.info("【{}】落盘终止, reason=未配置挂载目录(file-server.mount-path)", BIZ);
            throw new IllegalStateException("文件服务器上传失败：未配置挂载目录(file-server.mount-path)");
        }
        String dateDir = LocalDate.now().format(DATE_DIR_FORMAT);
        return Paths.get(fileServerProperties.getMountPath(),
                fileServerProperties.getSubDir(), dateDir, fileId.trim());
    }

    /**
     * 按路径分段做 URL 编码（UTF-8），保留 / 分隔符
     *
     * @param urlPath 基于 mount-path 的访问路径（以 / 开头）
     * @return 编码后的路径
     */
    private String encodeUrlPath(String urlPath) {
        return Arrays.stream(urlPath.split("/"))
                .map(segment -> URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20"))
                .collect(Collectors.joining("/"));
    }

    /**
     * 组装基于 mount-path 的访问路径
     *
     * <p>格式 {@code {mount-path}/{sub-dir}/{yyyyMMdd}/{fileId}/{fileName}}，
     * 统一 {@code /} 分隔并去除 Windows 盘符，保证跨平台生成的 URL 一致。</p>
     *
     * @param fileId   文件标识
     * @param fileName 落盘文件名
     * @return 访问路径（以 / 开头）
     */
    private String buildUrlPath(String fileId, String fileName) {
        String dateDir = LocalDate.now().format(DATE_DIR_FORMAT);
        return urlPathBase() + URL_SEPARATOR + Arrays.stream(new String[]{
                        fileServerProperties.getSubDir(), dateDir, fileId.trim(), fileName})
                .filter(StringUtils::hasText)
                .map(part -> part.replace('\\', '/').replaceAll("^/+|/+$", ""))
                .collect(Collectors.joining(URL_SEPARATOR));
    }

    /**
     * 规范化 mount-path 为访问路径前缀
     *
     * <p>统一 {@code /} 分隔、去除 Windows 盘符（如 {@code D:/oafiles → /oafiles}）、
     * 保证以 {@code /} 开头且不以 {@code /} 结尾。</p>
     *
     * @return 访问路径前缀，如 {@code /oafiles}
     */
    private String urlPathBase() {
        String base = fileServerProperties.getMountPath().replace('\\', '/');
        if (base.length() > 1 && base.charAt(1) == ':') {
            base = base.substring(2);
        }
        if (!base.startsWith(URL_SEPARATOR)) {
            base = URL_SEPARATOR + base;
        }
        while (base.length() > 1 && base.endsWith(URL_SEPARATOR)) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    /**
     * 将访问路径还原为本地可读路径
     *
     * <p>优先按配置的 mount-path 映射；存量 Windows 盘符形态（如 {@code /D:/oafiles/...}）
     * 去掉前导 {@code /} 后回退为本地绝对路径。</p>
     *
     * @param urlPath URL 解码后的访问路径
     * @return 本地文件路径
     */
    private Path resolveLocalPath(String urlPath) {
        String base = urlPathBase();
        if (urlPath.equals(base) || urlPath.startsWith(base + URL_SEPARATOR)) {
            String rest = urlPath.substring(base.length());
            String[] parts = Arrays.stream(rest.split(URL_SEPARATOR))
                    .filter(StringUtils::hasText)
                    .toArray(String[]::new);
            return Paths.get(fileServerProperties.getMountPath(), parts);
        }
        if (urlPath.matches("^/[A-Za-z]:/.*")) {
            return Paths.get(urlPath.substring(1));
        }
        return Paths.get(urlPath);
    }
}
