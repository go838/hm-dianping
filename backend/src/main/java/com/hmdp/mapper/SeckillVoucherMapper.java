package com.hmdp.mapper;

import com.hmdp.entity.SeckillVoucher;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * <p>
 * 秒杀优惠券表，与优惠券是一对一关系 Mapper 接口
 * </p>
 *
 * @author 虎哥
 * @since 2022-01-04
 */
public interface SeckillVoucherMapper extends BaseMapper<SeckillVoucher> {
    @org.apache.ibatis.annotations.Update(
        "UPDATE tb_seckill_voucher s JOIN tb_voucher v ON s.voucher_id = v.id " +
        "SET s.stock = s.stock - 1 WHERE s.voucher_id = #{id} AND s.stock > 0 " +
        "AND v.status = 1 AND v.type = 1 AND NOW() >= s.begin_time AND NOW() < s.end_time")
    int reserve(@org.apache.ibatis.annotations.Param("id") Long id);


}
