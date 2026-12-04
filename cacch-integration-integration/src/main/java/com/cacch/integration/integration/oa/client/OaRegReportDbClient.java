package com.cacch.integration.integration.oa.client;

import com.cacch.integration.common.config.oa.OaRegReportProperties;
import com.cacch.integration.integration.oa.client.dto.OaRegReportItemRow;
import com.cacch.integration.integration.oa.support.OaDbDialectSupport;
import com.cacch.integration.integration.oa.support.OaDbDialectSupport.DbProduct;
import com.cacch.integration.integration.oa.support.OaJdbcResultSetSupport;
import com.cacch.integration.integration.oa.support.OaRegReportItemMatcher;
import com.cacch.integration.integration.oa.support.ReadOnlyOaJdbcTemplate;
import com.cacch.integration.integration.sharedrive.client.dto.ShareDriveScannedItem;
import com.cacch.integration.integration.sharedrive.support.ShareDriveIpdpDirectorySupport;
import com.cacch.integration.integration.sharedrive.support.ShareDrivePathNormalizer;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 国内登记报告 OA 库查询客户端（只读 JOIN 主表与子表）
 *
 * <p><strong>禁止</strong>对 OA 库执行 UPDATE / INSERT / DELETE；附件绑定仅走 OA REST + CAP4 batch-update。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Slf4j
@Component
public class OaRegReportDbClient {

    private static final String BIZ = "国内登记报告";

    /**
     * 按国内登记名称查询主表 ID 时的分页大小（仅用于循环拉全量，不对外暴露）
     */
    private static final int FORM_MAIN_ID_PAGE_SIZE = 500;

    private final ObjectProvider<JdbcTemplate> oaJdbcTemplateProvider;
    private final OaRegReportProperties regReportProperties;

    public OaRegReportDbClient(@Qualifier("oaJdbcTemplate") ObjectProvider<JdbcTemplate> oaJdbcTemplateProvider,
                               OaRegReportProperties regReportProperties) {
        this.oaJdbcTemplateProvider = oaJdbcTemplateProvider;
        this.regReportProperties = regReportProperties;
    }

    /**
     * 按游标分页拉取下一批 OA 主表 ID（{@code id > afterFormMainId}，升序）
     *
     * @param afterFormMainIdExclusive 上一批最大主表 ID；0 表示从最小 ID 开始
     * @param limit                    本批最多主表数
     * @param ownerNameFilter          可选登记负责人精确过滤（测试联调）
     * @return 主表 ID 列表，无数据时返回空列表
     */
    public List<String> listFormMainIdsAfterCursor(String afterFormMainIdExclusive,
                                                   int limit,
                                                   String ownerNameFilter) {
        return listFormMainIdsAfterCursor(afterFormMainIdExclusive, limit, ownerNameFilter, null);
    }

    /**
     * 按游标分页拉取下一批 OA 主表 ID，并支持按国内登记名称（FIELD0308）过滤
     *
     * @param afterFormMainIdExclusive 上一批最大主表 ID；0 表示从最小 ID 开始
     * @param limit                    本批最多主表数
     * @param ownerNameFilter          可选登记负责人精确过滤（测试联调）
     * @param domesticRegNames         可选国内登记名称集合；空表示不过滤（全量）
     * @return 主表 ID 列表，无数据时返回空列表
     */
    public List<String> listFormMainIdsAfterCursor(String afterFormMainIdExclusive,
                                                   int limit,
                                                   String ownerNameFilter,
                                                   List<String> domesticRegNames) {
        if (limit <= 0) {
            return Collections.emptyList();
        }
        JdbcTemplate jdbc = oaJdbcTemplateProvider.getIfAvailable();
        if (jdbc == null) {
            log.info("【{}】主表游标查询终止, reason=OA数据源未配置", BIZ);
            return Collections.emptyList();
        }
        DbProduct product = OaDbDialectSupport.detect(jdbc);
        return listFormMainIds(jdbc, product, limit, ownerNameFilter, afterFormMainIdExclusive, domesticRegNames);
    }

    /**
     * 按国内登记名称（FIELD0308）查询全部主表 ID
     *
     * <p>名称精确匹配（首尾空白忽略），用于按名称触发附件同步。</p>
     *
     * @param domesticRegNames 国内登记名称集合；空或全空白时返回空列表
     * @return 主表 ID 列表（升序、去重）；OA 数据源未配置时返回空列表
     */
    public List<String> listFormMainIdsByDomesticRegNames(List<String> domesticRegNames) {
        List<String> names = domesticRegNames == null ? Collections.emptyList()
                : domesticRegNames.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .distinct()
                .toList();
        if (names.isEmpty()) {
            return Collections.emptyList();
        }
        JdbcTemplate jdbc = oaJdbcTemplateProvider.getIfAvailable();
        if (jdbc == null) {
            log.info("【{}】按国内登记名称查主表终止, reason=OA数据源未配置", BIZ);
            return Collections.emptyList();
        }
        DbProduct product = OaDbDialectSupport.detect(jdbc);
        List<String> all = new ArrayList<>();
        String cursor = "0";
        while (true) {
            List<String> batch = listFormMainIds(
                    jdbc, product, FORM_MAIN_ID_PAGE_SIZE, null, cursor, names);
            if (batch.isEmpty()) {
                break;
            }
            all.addAll(batch);
            if (batch.size() < FORM_MAIN_ID_PAGE_SIZE) {
                break;
            }
            cursor = batch.getLast();
        }
        List<String> ids = all.stream().filter(StringUtils::hasText).distinct().toList();
        log.info("【{}】按国内登记名称查主表完成, domesticRegNames={}, formMainIdCount={}", BIZ, names, ids.size());
        return ids;
    }

    /**
     * 按主表 ID 列表拉取资料子表行（不做子表行数截断）
     *
     * @param formMainIds 主表 ID 列表，不可为空
     * @return 资料行列表
     */
    public List<OaRegReportItemRow> listItemRowsByFormMainIds(List<String> formMainIds) {
        if (formMainIds == null || formMainIds.isEmpty()) {
            return Collections.emptyList();
        }
        JdbcTemplate jdbc = oaJdbcTemplateProvider.getIfAvailable();
        if (jdbc == null) {
            return Collections.emptyList();
        }
        DbProduct product = OaDbDialectSupport.detect(jdbc);
        return queryItemRows(jdbc, product, formMainIds, 0, null, false);
    }

    /**
     * 按产品名称（主表 field0160 / IPDP 名称）查询主表 ID 列表
     *
     * <p>精确匹配 TRIM 后的 field0160；同一产品名称可能对应多个主表（不同项目编号）。</p>
     *
     * @param productName 产品名称，对应 OA field0160
     * @return 主表 ID 列表（升序）；无匹配或 OA 未配置时返回空列表
     */
    public List<String> listFormMainIdsByProductName(String productName) {
        if (!StringUtils.hasText(productName)) {
            return Collections.emptyList();
        }
        JdbcTemplate jdbc = oaJdbcTemplateProvider.getIfAvailable();
        if (jdbc == null) {
            log.info("【{}】按产品名称查主表终止, reason=OA数据源未配置", BIZ);
            return Collections.emptyList();
        }
        DbProduct product = OaDbDialectSupport.detect(jdbc);
        String mainTable = regReportProperties.getFormMainTable();
        String subTable = regReportProperties.getFormSubTable();
        String fieldIpdp = regReportProperties.getFieldIpdpName();
        String subFk = regReportProperties.getSubTableFk();
        String ipdpColumn = OaDbDialectSupport.castColumnAsText("m." + fieldIpdp, product);
        String formMainIdSelect = OaDbDialectSupport.selectFormMainIdColumn("m", product);

        String sql = """
                SELECT DISTINCT %s
                FROM %s m
                INNER JOIN %s s ON s.%s = m.id
                WHERE TRIM(%s) = ?
                ORDER BY m.id
                """.formatted(formMainIdSelect, mainTable, subTable, subFk, ipdpColumn);

        ReadOnlyOaJdbcTemplate.assertSelectOnly(sql);
        String trimmed = productName.trim();
        log.info("【{}】按产品名称查主表, productName={}", BIZ, trimmed);
        try {
            List<String> ids = jdbc.query(sql,
                    (rs, rowNum) -> OaJdbcResultSetSupport.readIdAsString(rs, "form_main_id"),
                    trimmed);
            List<String> distinct = ids.stream().filter(StringUtils::hasText).distinct().toList();
            if (distinct.isEmpty()) {
                log.info("【{}】按产品名称查主表无结果, productName={}", BIZ, trimmed);
            } else {
                log.info("【{}】按产品名称查主表命中, productName={}, formMainIds={}", BIZ, trimmed, distinct);
            }
            return distinct;
        } catch (Exception e) {
            log.info("【{}】按产品名称查主表失败, productName={}, reason={}", BIZ, trimmed, e.getMessage());
            log.error("【{}】按产品名称查主表异常, productName={}", BIZ, trimmed, e);
            throw e;
        }
    }

    /**
     * 按共享盘两级目录反查 OA 资料行（国内登记名称 + 项目编号 + 资料项目）
     *
     * @param scanned         共享盘扫描结果
     * @param formMainId      可选主表 ID 过滤
     * @param hintFormMainIds 主表游标批次 ID，用于补充反查与多条命中消歧
     * @return 匹配的资料行；无匹配或歧义时返回 null
     */
    public OaRegReportItemRow findItemRowByDirectory(ShareDriveScannedItem scanned,
                                                     Long formMainId,
                                                     List<String> hintFormMainIds) {
        if (scanned == null) {
            return null;
        }
        if (formMainId != null && formMainId > 0) {
            List<OaRegReportItemRow> rows = listItemRowsByFormMainIds(List.of(String.valueOf(formMainId)));
            return OaRegReportItemMatcher.match(rows, scanned, String.valueOf(formMainId));
        }
        if (hintFormMainIds != null && !hintFormMainIds.isEmpty()) {
            List<OaRegReportItemRow> hintRows = listItemRowsByFormMainIds(hintFormMainIds);
            OaRegReportItemRow matched = OaRegReportItemMatcher.match(hintRows, scanned, null, hintFormMainIds);
            if (matched != null) {
                return matched;
            }
        }
        List<OaRegReportItemRow> registrationRows = listItemRowsByRegistrationAndItem(
                scanned.registrationName(), scanned.projectNo(), scanned.itemName());
        OaRegReportItemRow matched = OaRegReportItemMatcher.match(registrationRows, scanned, null, hintFormMainIds);
        if (matched != null) {
            return matched;
        }
        if (!registrationRows.isEmpty()) {
            log.info("【{}】国内登记名称+项目编号+资料项目已命中但未能消歧, registrationName={}, projectNo={}, item={}, rowCount={}, formMainIds={}",
                    BIZ, scanned.registrationName(), scanned.projectNo(), scanned.itemName(),
                    registrationRows.size(),
                    registrationRows.stream()
                            .map(OaRegReportItemRow::formMainId)
                            .filter(StringUtils::hasText)
                            .distinct()
                            .limit(10)
                            .toList());
        }
        return null;
    }

    /**
     * 按国内登记名称（field0308）+ 项目编号（field0164）+ 资料项目拉取候选行
     *
     * <p>OA 国内登记名称为空时不做名称限制，仅按项目编号与资料项目过滤。</p>
     *
     * @param registrationName 国内登记名称（共享盘 L1 解析出的 field0308，可为空）
     * @param projectNo        项目编号（共享盘 L1 解析出的 field0164）
     * @param itemName         资料项目名称（共享盘 L2 目录名）
     * @return 候选资料行，无数据时返回空列表
     */
    public List<OaRegReportItemRow> listItemRowsByRegistrationAndItem(String registrationName,
                                                                      String projectNo,
                                                                      String itemName) {
        if (!StringUtils.hasText(projectNo) || !StringUtils.hasText(itemName)) {
            return Collections.emptyList();
        }
        JdbcTemplate jdbc = oaJdbcTemplateProvider.getIfAvailable();
        if (jdbc == null) {
            return Collections.emptyList();
        }
        DbProduct product = OaDbDialectSupport.detect(jdbc);
        List<OaRegReportItemRow> rows = queryItemRowsByItemName(jdbc, product, itemName.trim());
        if (rows.isEmpty()) {
            log.info("【{}】按资料项目精确反查无结果, item={}, 尝试子串匹配", BIZ, itemName);
            rows = queryItemRowsByItemNameContains(jdbc, product, itemName.trim());
        }
        List<OaRegReportItemRow> matched = rows.stream()
                .filter(row -> ShareDriveIpdpDirectorySupport.matchesProjectNo(row.ipdpProjectNo(), projectNo))
                .filter(row -> matchesRegistrationName(row.domesticRegName(), registrationName))
                .toList();
        log.info("【{}】按国内登记名称+field0164+资料项目反查, registrationName={}, projectNo={}, item={}, sqlRowCount={}, matchedCount={}",
                BIZ, registrationName, projectNo, itemName, rows.size(), matched.size());
        return matched;
    }

    /**
     * 匹配国内登记名称：OA field0308 为空时不限制
     */
    private static boolean matchesRegistrationName(String oaRegistrationName, String diskRegistrationName) {
        if (!StringUtils.hasText(oaRegistrationName)) {
            return true;
        }
        return ShareDrivePathNormalizer.matchesDirectoryNameLoosely(
                ShareDriveIpdpDirectorySupport.normalizeRegistrationName(oaRegistrationName),
                ShareDriveIpdpDirectorySupport.normalizeRegistrationName(diskRegistrationName));
    }

    private List<OaRegReportItemRow> queryItemRowsByItemName(JdbcTemplate jdbc,
                                                             DbProduct product,
                                                             String itemName) {
        return queryItemRowsByItemPredicate(jdbc, product, "TRIM(%s) = ?", List.of(itemName));
    }

    private List<OaRegReportItemRow> queryItemRowsByItemNameContains(JdbcTemplate jdbc,
                                                                     DbProduct product,
                                                                     String itemName) {
        String predicate = switch (product) {
            case ORACLE -> "INSTR(TRIM(%s), ?) > 0";
            case SQL_SERVER -> "CHARINDEX(?, TRIM(%s)) > 0";
            case LIMIT -> "TRIM(%s) LIKE CONCAT('%%', ?, '%%')";
        };
        return queryItemRowsByItemPredicate(jdbc, product, predicate, List.of(itemName));
    }

    private List<OaRegReportItemRow> queryItemRowsByItemPredicate(JdbcTemplate jdbc,
                                                                  DbProduct product,
                                                                  String itemPredicateTemplate,
                                                                  List<Object> args) {
        String mainTable = regReportProperties.getFormMainTable();
        String subTable = regReportProperties.getFormSubTable();
        String fieldOwner = regReportProperties.getFieldOwner();
        String fieldIpdp = regReportProperties.getFieldIpdpName();
        String fieldIpdpProjectNo = regReportProperties.getFieldIpdpProjectNo();
        String fieldItem = regReportProperties.getFieldItemName();
        String fieldItemSeq = regReportProperties.getFieldItemSeq();
        String fieldAttachment = regReportProperties.getAttachmentField();
        String fieldItemRequired = regReportProperties.getFieldItemRequired();
        String subFk = regReportProperties.getSubTableFk();
        String orgMemberTable = regReportProperties.getOrgMemberTable();
        String ownerJoin = OaDbDialectSupport.buildOwnerMemberJoin(orgMemberTable, "m", fieldOwner, product);
        String ownerNameSelect = OaDbDialectSupport.selectOwnerNameColumn("m", fieldOwner, product);
        String itemRowSelect = buildItemRowSelectClause(
                product, ownerNameSelect, fieldIpdp, fieldIpdpProjectNo,
                regReportProperties.getFieldDomesticRegName(), fieldItem, fieldItemSeq, fieldAttachment, fieldItemRequired);
        String itemText = OaDbDialectSupport.castColumnAsText("s." + fieldItem, product);
        String itemPredicate = itemPredicateTemplate.formatted(itemText);

        String sql = """
                SELECT %s
                FROM %s m
                %s
                INNER JOIN %s s ON s.%s = m.id
                WHERE %s
                """.formatted(itemRowSelect, mainTable, ownerJoin, subTable, subFk, itemPredicate);

        ReadOnlyOaJdbcTemplate.assertSelectOnly(sql);
        try {
            return jdbc.query(sql, new ItemRowMapper(), args.toArray());
        } catch (Exception e) {
            log.info("【{}】按资料项目反查失败, itemPredicate={}, reason={}", BIZ, itemPredicate, e.getMessage());
            throw e;
        }
    }

    private List<String> listFormMainIds(JdbcTemplate jdbc,
                                         DbProduct product,
                                         int formBatchSize,
                                         String ownerNameFilter,
                                         String afterFormMainIdExclusive,
                                         List<String> domesticRegNames) {
        String mainTable = regReportProperties.getFormMainTable();
        String subTable = regReportProperties.getFormSubTable();
        String fieldOwner = regReportProperties.getFieldOwner();
        String subFk = regReportProperties.getSubTableFk();
        String orgMemberTable = regReportProperties.getOrgMemberTable();
        String ownerJoin = OaDbDialectSupport.buildOwnerMemberJoin(orgMemberTable, "m", fieldOwner, product);
        String ownerFilterClause = OaDbDialectSupport.ownerNameEqualsClause("m", fieldOwner, product);
        String formMainIdSelect = OaDbDialectSupport.selectFormMainIdColumn("m", product);

        String sql = """
                SELECT DISTINCT %s
                FROM %s m
                %s
                INNER JOIN %s s ON s.%s = m.id
                """.formatted(formMainIdSelect, mainTable, ownerJoin, subTable, subFk);

        List<Object> args = new ArrayList<>();
        boolean hasWhere = false;
        if (StringUtils.hasText(afterFormMainIdExclusive) && !"0".equals(afterFormMainIdExclusive.trim())) {
            sql += " WHERE m.id > ?";
            args.add(new BigDecimal(afterFormMainIdExclusive.trim()));
            hasWhere = true;
        }
        if (StringUtils.hasText(ownerNameFilter)) {
            sql += hasWhere ? " AND " : " WHERE ";
            sql += ownerFilterClause;
            String trimmed = ownerNameFilter.trim();
            args.add(trimmed);
            args.add(trimmed);
            hasWhere = true;
        }
        List<String> normalizedRegNames = domesticRegNames == null ? Collections.emptyList()
                : domesticRegNames.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .distinct()
                .toList();
        if (!normalizedRegNames.isEmpty()) {
            String domesticColumn = OaDbDialectSupport.castColumnAsText(
                    "m." + regReportProperties.getFieldDomesticRegName(), product);
            String placeholders = normalizedRegNames.stream().map(name -> "?").collect(Collectors.joining(", "));
            sql += hasWhere ? " AND " : " WHERE ";
            sql += domesticColumn + " IN (" + placeholders + ")";
            args.addAll(normalizedRegNames);
        }
        sql += " ORDER BY m.id";

        sql = OaDbDialectSupport.appendPagination(sql, args, formBatchSize, product);
        ReadOnlyOaJdbcTemplate.assertSelectOnly(sql);

        List<String> ids = jdbc.query(sql,
                (rs, rowNum) -> OaJdbcResultSetSupport.readIdAsString(rs, "form_main_id"),
                args.toArray());
        return ids.stream().filter(StringUtils::hasText).distinct().toList();
    }

    private List<OaRegReportItemRow> queryItemRows(JdbcTemplate jdbc,
                                                   DbProduct product,
                                                   List<String> formMainIds,
                                                   int subRowBatchSize,
                                                   String ownerNameFilter,
                                                   boolean applySubRowLimit) {
        if (formMainIds.isEmpty()) {
            return Collections.emptyList();
        }

        String mainTable = regReportProperties.getFormMainTable();
        String subTable = regReportProperties.getFormSubTable();
        String fieldOwner = regReportProperties.getFieldOwner();
        String fieldIpdp = regReportProperties.getFieldIpdpName();
        String fieldIpdpProjectNo = regReportProperties.getFieldIpdpProjectNo();
        String fieldItem = regReportProperties.getFieldItemName();
        String fieldAttachment = regReportProperties.getAttachmentField();
        String subFk = regReportProperties.getSubTableFk();
        String orgMemberTable = regReportProperties.getOrgMemberTable();
        String ownerJoin = OaDbDialectSupport.buildOwnerMemberJoin(orgMemberTable, "m", fieldOwner, product);
        String ownerNameSelect = OaDbDialectSupport.selectOwnerNameColumn("m", fieldOwner, product);
        String ownerFilterClause = OaDbDialectSupport.ownerNameEqualsClause("m", fieldOwner, product);
        String fieldItemRequired = regReportProperties.getFieldItemRequired();
        String fieldItemSeq = regReportProperties.getFieldItemSeq();
        String itemRowSelect = buildItemRowSelectClause(
                product, ownerNameSelect, fieldIpdp, fieldIpdpProjectNo,
                regReportProperties.getFieldDomesticRegName(), fieldItem, fieldItemSeq, fieldAttachment, fieldItemRequired);

        String inPlaceholders = formMainIds.stream().map(id -> "?").collect(Collectors.joining(", "));

        String sql = """
                SELECT %s
                FROM %s m
                %s
                INNER JOIN %s s ON s.%s = m.id
                WHERE m.id IN (%s)
                """.formatted(itemRowSelect, mainTable, ownerJoin, subTable, subFk, inPlaceholders);

        List<Object> args = formMainIds.stream()
                .filter(StringUtils::hasText)
                .map(id -> new BigDecimal(id.trim()))
                .collect(Collectors.toCollection(ArrayList::new));
        if (StringUtils.hasText(ownerNameFilter)) {
            sql += " AND " + ownerFilterClause;
            String trimmed = ownerNameFilter.trim();
            args.add(trimmed);
            args.add(trimmed);
        }
        sql += " ORDER BY m.id, s.id";

        if (applySubRowLimit && subRowBatchSize > 0) {
            sql = OaDbDialectSupport.appendPagination(sql, args, subRowBatchSize, product);
        }

        ReadOnlyOaJdbcTemplate.assertSelectOnly(sql);
        log.info("【{}】查询资料子表, formCount={}, subRowLimit={}, ownerNameFilter={}",
                BIZ, formMainIds.size(), applySubRowLimit ? subRowBatchSize : "无", ownerNameFilter);

        try {
            List<OaRegReportItemRow> rows = jdbc.query(sql, new ItemRowMapper(), args.toArray());
            logDistinctProjects(rows);
            log.info("【{}】查询资料列表完成, formCount={}, subRowCount={}, ownerFilter={}",
                    BIZ, formMainIds.size(), rows.size(), ownerNameFilter);
            return rows;
        } catch (Exception e) {
            log.info("【{}】查询资料列表失败, formMainIds={}, reason={}", BIZ, formMainIds, e.getMessage());
            log.error("【{}】查询资料列表异常, formMainIds={}", BIZ, formMainIds, e);
            throw e;
        }
    }

    private void logDistinctProjects(List<OaRegReportItemRow> rows) {
        Set<String> projects = new LinkedHashSet<>();
        for (OaRegReportItemRow row : rows) {
            if (row.formMainId() != null && StringUtils.hasText(row.ipdpName())) {
                projects.add(row.formMainId() + ":" + row.ipdpName() + "(" + row.ipdpProjectNo() + ")");
            }
        }
        log.info("【{}】本批次覆盖 IPDP 项目数={}, 项目={}", BIZ, projects.size(), projects);
    }

    private static String buildItemRowSelectClause(DbProduct product,
                                                   String ownerNameSelect,
                                                   String fieldIpdp,
                                                   String fieldIpdpProjectNo,
                                                   String fieldDomesticRegName,
                                                   String fieldItem,
                                                   String fieldItemSeq,
                                                   String fieldAttachment,
                                                   String fieldItemRequired) {
        return String.join(", ",
                OaDbDialectSupport.selectFormMainIdColumn("m", product),
                ownerNameSelect,
                OaDbDialectSupport.selectTextColumn("m", fieldIpdp, "ipdp_name", product),
                OaDbDialectSupport.selectTextColumn("m", fieldIpdpProjectNo, "ipdp_project_no", product),
                OaDbDialectSupport.selectTextColumn("m", fieldDomesticRegName, "domestic_reg_name", product),
                OaDbDialectSupport.selectSubRowIdColumn("s", product),
                OaDbDialectSupport.selectTextColumn("s", fieldItemSeq, "item_seq", product),
                OaDbDialectSupport.selectTextColumn("s", fieldItem, "item_name", product),
                OaDbDialectSupport.selectTextColumn("s", fieldAttachment, "current_attachment_ref", product),
                OaDbDialectSupport.selectTextColumn("s", fieldItemRequired, "item_required", product));
    }

    private static final class ItemRowMapper implements RowMapper<OaRegReportItemRow> {

        @Override
        public OaRegReportItemRow mapRow(@NonNull ResultSet rs, int rowNum) throws SQLException {
            String formMainId = OaJdbcResultSetSupport.readIdAsString(rs, "form_main_id");
            String ownerName = OaJdbcResultSetSupport.readString(rs, "owner_name");
            String ipdpName = OaJdbcResultSetSupport.readString(rs, "ipdp_name");
            String ipdpProjectNo = OaJdbcResultSetSupport.readString(rs, "ipdp_project_no");
            String domesticRegName = OaJdbcResultSetSupport.readString(rs, "domestic_reg_name");
            String subRowId = OaJdbcResultSetSupport.readIdAsString(rs, "sub_row_id");
            String itemSeq = OaJdbcResultSetSupport.readString(rs, "item_seq");
            String itemName = OaJdbcResultSetSupport.readString(rs, "item_name");
            String attachmentRef = OaJdbcResultSetSupport.readString(rs, "current_attachment_ref");
            String itemRequired = OaJdbcResultSetSupport.readString(rs, "item_required");
            return new OaRegReportItemRow(
                    formMainId,
                    ownerName,
                    ipdpName,
                    ipdpProjectNo,
                    domesticRegName,
                    subRowId,
                    itemSeq,
                    itemName,
                    attachmentRef,
                    itemRequired);
        }
    }
}
