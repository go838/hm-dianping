package com.hmdp.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.Result;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.SeckillVoucherMapper;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.service.IVoucherOrderService;
import com.hmdp.utils.RedisIDWorker;
import com.hmdp.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class VoucherOrderServiceImpl extends ServiceImpl<VoucherOrderMapper, VoucherOrder>
        implements IVoucherOrderService {
    private final SeckillVoucherMapper stock;
    private final RedisIDWorker ids;
    private final VoucherOrderMapper orders;

    @Override
    @Transactional
    public Result seckillVoucher(Long voucherId) {
        Long userId = UserHolder.getUser().getId();
        if (stock.reserve(voucherId) != 1) {
            return Result.fail("优惠券不存在、未在活动期或已售罄");
        }
        VoucherOrder order = new VoucherOrder();
        order.setId(ids.nextID("order"));
        order.setUserId(userId);
        order.setVoucherId(voucherId);
        // 唯一索引拒绝重复下单。异常交给事务代理回滚库存后再由控制器处理。
        if (orders.insert(order) != 1) throw new IllegalStateException("订单未写入");
        return Result.ok(order.getId().toString());
    }
}
