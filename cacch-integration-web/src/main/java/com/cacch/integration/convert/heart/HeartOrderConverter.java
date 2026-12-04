package com.cacch.integration.convert.heart;

import com.cacch.integration.common.dto.heart.HeartOrderBatchSubmitResult;
import com.cacch.integration.common.dto.heart.HeartOrderItemSubmitResult;
import com.cacch.integration.dto.heart.vo.HeartOrderBatchSubmitVO;
import com.cacch.integration.dto.heart.vo.HeartOrderItemSubmitVO;
import org.mapstruct.Mapper;

import java.util.List;

/**
 * Heart 客户 PO 订单模块 MapStruct 转换器
 *
 * @author hongfu_zhou@cacch.com
 */
@Mapper(componentModel = "spring")
public interface HeartOrderConverter {

    /**
     * 批量提交结果转返回体
     *
     * @param result 批量提交结果
     * @return 批量提交 VO
     */
    HeartOrderBatchSubmitVO toBatchSubmitVO(HeartOrderBatchSubmitResult result);

    /**
     * 单条提交结果转返回体
     *
     * @param result 单条提交结果
     * @return 单条提交 VO
     */
    HeartOrderItemSubmitVO toItemSubmitVO(HeartOrderItemSubmitResult result);

    /**
     * 单条提交结果列表转返回体列表
     *
     * @param results 单条提交结果列表
     * @return 单条提交 VO 列表
     */
    List<HeartOrderItemSubmitVO> toItemSubmitVOList(List<HeartOrderItemSubmitResult> results);
}
