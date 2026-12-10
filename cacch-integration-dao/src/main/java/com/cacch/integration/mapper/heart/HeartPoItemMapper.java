package com.cacch.integration.mapper.heart;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.entity.heart.HeartPoItemDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * Heart 客户 PO 明细行 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface HeartPoItemMapper extends BaseMapper<HeartPoItemDO> {

    String TABLE_NAME = "t_integration_crm_heart_po_item";

    /**
     * 按在线表格明细行 UPSERT PO 子表
     *
     * <p>以 {@code (po_id, line_no)} 为冲突键，行号按同一 PO 在表格中的行序从 1 开始编号；
     * 冲突时仅覆盖表格来源列（表格值为空时保留库内原值），商品对象 ID、BOM 版本 ID、数据来源等已补全列不覆盖。</p>
     *
     * @param item 表格来源的明细数据，主键、PO 主键与行号必须赋值
     */
    @Insert("INSERT INTO " + TABLE_NAME + " (id, po_id, line_no, product_name, spec, pd_code, carton_count, liters, "
            + "unit_price, amount, density, net_weight, net_weight_with_carton, volume, carton_gross_weight, gross_weight, "
            + "empty_carton_sets, gross_weight_with_extra_carton, cost_price, no_pallet_unit_price, package_fee, "
            + "credit_insurance_fee, other_fee, cost_total, gross_profit, gross_margin_rate, remark, "
            + "created_at, updated_at, is_deleted) "
            + "VALUES (#{item.id}, #{item.poId}, #{item.lineNo}, #{item.productName}, #{item.spec}, #{item.pdCode}, "
            + "#{item.cartonCount}, #{item.liters}, #{item.unitPrice}, #{item.amount}, #{item.density}, #{item.netWeight}, "
            + "#{item.netWeightWithCarton}, #{item.volume}, #{item.cartonGrossWeight}, #{item.grossWeight}, "
            + "#{item.emptyCartonSets}, #{item.grossWeightWithExtraCarton}, #{item.costPrice}, #{item.noPalletUnitPrice}, "
            + "#{item.packageFee}, #{item.creditInsuranceFee}, #{item.otherFee}, #{item.costTotal}, #{item.grossProfit}, "
            + "#{item.grossMarginRate}, #{item.remark}, NOW(), NOW(), 0) "
            + "ON CONFLICT (po_id, line_no) WHERE is_deleted = 0 DO UPDATE SET "
            + "product_name = COALESCE(EXCLUDED.product_name, " + TABLE_NAME + ".product_name), "
            + "spec = COALESCE(EXCLUDED.spec, " + TABLE_NAME + ".spec), "
            + "pd_code = COALESCE(EXCLUDED.pd_code, " + TABLE_NAME + ".pd_code), "
            + "carton_count = COALESCE(EXCLUDED.carton_count, " + TABLE_NAME + ".carton_count), "
            + "liters = COALESCE(EXCLUDED.liters, " + TABLE_NAME + ".liters), "
            + "unit_price = COALESCE(EXCLUDED.unit_price, " + TABLE_NAME + ".unit_price), "
            + "amount = COALESCE(EXCLUDED.amount, " + TABLE_NAME + ".amount), "
            + "density = COALESCE(EXCLUDED.density, " + TABLE_NAME + ".density), "
            + "net_weight = COALESCE(EXCLUDED.net_weight, " + TABLE_NAME + ".net_weight), "
            + "net_weight_with_carton = COALESCE(EXCLUDED.net_weight_with_carton, " + TABLE_NAME + ".net_weight_with_carton), "
            + "volume = COALESCE(EXCLUDED.volume, " + TABLE_NAME + ".volume), "
            + "carton_gross_weight = COALESCE(EXCLUDED.carton_gross_weight, " + TABLE_NAME + ".carton_gross_weight), "
            + "gross_weight = COALESCE(EXCLUDED.gross_weight, " + TABLE_NAME + ".gross_weight), "
            + "empty_carton_sets = COALESCE(EXCLUDED.empty_carton_sets, " + TABLE_NAME + ".empty_carton_sets), "
            + "gross_weight_with_extra_carton = COALESCE(EXCLUDED.gross_weight_with_extra_carton, "
            + TABLE_NAME + ".gross_weight_with_extra_carton), "
            + "cost_price = COALESCE(EXCLUDED.cost_price, " + TABLE_NAME + ".cost_price), "
            + "no_pallet_unit_price = COALESCE(EXCLUDED.no_pallet_unit_price, " + TABLE_NAME + ".no_pallet_unit_price), "
            + "package_fee = COALESCE(EXCLUDED.package_fee, " + TABLE_NAME + ".package_fee), "
            + "credit_insurance_fee = COALESCE(EXCLUDED.credit_insurance_fee, " + TABLE_NAME + ".credit_insurance_fee), "
            + "other_fee = COALESCE(EXCLUDED.other_fee, " + TABLE_NAME + ".other_fee), "
            + "cost_total = COALESCE(EXCLUDED.cost_total, " + TABLE_NAME + ".cost_total), "
            + "gross_profit = COALESCE(EXCLUDED.gross_profit, " + TABLE_NAME + ".gross_profit), "
            + "gross_margin_rate = COALESCE(EXCLUDED.gross_margin_rate, " + TABLE_NAME + ".gross_margin_rate), "
            + "remark = COALESCE(EXCLUDED.remark, " + TABLE_NAME + ".remark), "
            + "updated_at = NOW()")
    void upsertFromSheet(@Param("item") HeartPoItemDO item);
}
