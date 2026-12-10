package com.cacch.integration.mapper.heart;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cacch.integration.common.constant.heart.HeartPoProcessStatusConstants;
import com.cacch.integration.entity.heart.HeartPoDO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * Heart 客户 PO 订单数据 Mapper
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper
public interface HeartPoMapper extends BaseMapper<HeartPoDO> {

    String TABLE_NAME = "t_integration_crm_heart_po";

    /**
     * 按在线表格行 UPSERT PO 主表
     *
     * <p>以 {@code po_no} 为冲突键：新插入时流程状态置为 {@code SERIAL_NUMBERED}（表格行的 CAC PO 号已分配）；
     * 冲突时仅覆盖表格来源列（表格值为空时保留库内原值），港口/目的地对象 ID、信用余额、附件、
     * 流程状态、认领信息、失败原因等已补全或流程列不覆盖。</p>
     *
     * @param po 表格来源的 PO 数据，主键与 PO 号必须赋值
     */
    @Insert("INSERT INTO " + TABLE_NAME + " (id, po_no, cac_po_no, port_of_loading, port_of_discharge, destination_name, "
            + "shipping_line, container_type, packing_type, etd, remark, total_cartons, total_liters, total_volume, "
            + "total_amount, total_cost, total_gross_profit, gross_margin_rate, settlement_unit_price, usd_gross_profit, "
            + "usd_assess_price, order_status, process_status, created_at, updated_at, is_deleted) "
            + "VALUES (#{po.id}, #{po.poNo}, #{po.cacPoNo}, #{po.portOfLoading}, #{po.portOfDischarge}, "
            + "#{po.destinationName}, #{po.shippingLine}, #{po.containerType}, #{po.packingType}, #{po.etd}, #{po.remark}, "
            + "#{po.totalCartons}, #{po.totalLiters}, #{po.totalVolume}, #{po.totalAmount}, #{po.totalCost}, "
            + "#{po.totalGrossProfit}, #{po.grossMarginRate}, #{po.settlementUnitPrice}, #{po.usdGrossProfit}, "
            + "#{po.usdAssessPrice}, #{po.orderStatus}, '" + HeartPoProcessStatusConstants.SERIAL_NUMBERED
            + "', NOW(), NOW(), 0) "
            + "ON CONFLICT (po_no) WHERE is_deleted = 0 DO UPDATE SET "
            + "cac_po_no = COALESCE(EXCLUDED.cac_po_no, " + TABLE_NAME + ".cac_po_no), "
            + "port_of_loading = COALESCE(EXCLUDED.port_of_loading, " + TABLE_NAME + ".port_of_loading), "
            + "port_of_discharge = COALESCE(EXCLUDED.port_of_discharge, " + TABLE_NAME + ".port_of_discharge), "
            + "destination_name = COALESCE(" + TABLE_NAME + ".destination_name, EXCLUDED.destination_name), "
            + "shipping_line = COALESCE(EXCLUDED.shipping_line, " + TABLE_NAME + ".shipping_line), "
            + "container_type = COALESCE(EXCLUDED.container_type, " + TABLE_NAME + ".container_type), "
            + "packing_type = COALESCE(EXCLUDED.packing_type, " + TABLE_NAME + ".packing_type), "
            + "etd = COALESCE(EXCLUDED.etd, " + TABLE_NAME + ".etd), "
            + "remark = COALESCE(EXCLUDED.remark, " + TABLE_NAME + ".remark), "
            + "total_cartons = COALESCE(EXCLUDED.total_cartons, " + TABLE_NAME + ".total_cartons), "
            + "total_liters = COALESCE(EXCLUDED.total_liters, " + TABLE_NAME + ".total_liters), "
            + "total_volume = COALESCE(EXCLUDED.total_volume, " + TABLE_NAME + ".total_volume), "
            + "total_amount = COALESCE(EXCLUDED.total_amount, " + TABLE_NAME + ".total_amount), "
            + "total_cost = COALESCE(EXCLUDED.total_cost, " + TABLE_NAME + ".total_cost), "
            + "total_gross_profit = COALESCE(EXCLUDED.total_gross_profit, " + TABLE_NAME + ".total_gross_profit), "
            + "gross_margin_rate = COALESCE(EXCLUDED.gross_margin_rate, " + TABLE_NAME + ".gross_margin_rate), "
            + "settlement_unit_price = COALESCE(EXCLUDED.settlement_unit_price, " + TABLE_NAME + ".settlement_unit_price), "
            + "usd_gross_profit = COALESCE(EXCLUDED.usd_gross_profit, " + TABLE_NAME + ".usd_gross_profit), "
            + "usd_assess_price = COALESCE(EXCLUDED.usd_assess_price, " + TABLE_NAME + ".usd_assess_price), "
            + "order_status = COALESCE(EXCLUDED.order_status, " + TABLE_NAME + ".order_status), "
            + "updated_at = NOW()")
    void upsertFromSheet(@Param("po") HeartPoDO po);
}
