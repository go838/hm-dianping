package com.hmdp.service.impl;

import com.hmdp.dto.UserDTO;
import com.hmdp.dto.Result;
import com.hmdp.entity.VoucherOrder;
import com.hmdp.mapper.SeckillVoucherMapper;
import com.hmdp.mapper.VoucherOrderMapper;
import com.hmdp.utils.RedisIDWorker;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FlowTest {
    private final SeckillVoucherMapper stock = mock(SeckillVoucherMapper.class);
    private final RedisIDWorker ids = mock(RedisIDWorker.class);
    private final VoucherOrderMapper orders = mock(VoucherOrderMapper.class);
    private final VoucherOrderServiceImpl service = new VoucherOrderServiceImpl(stock, ids, orders);

    @BeforeEach void login() {
        UserDTO user = new UserDTO();
        user.setId(7L);
        UserHolder.saveUser(user);
    }
    @AfterEach void logout() { UserHolder.removeUser(); }

    @Test void streakEndsAtGap() {
        assertEquals(2, UserServiceImpl.streak(0b11011L));
        assertEquals(0, UserServiceImpl.streak(0b1110L));
        assertEquals(31, UserServiceImpl.streak(2147483647L));
        assertEquals(0, UserServiceImpl.streak(null));
    }
    @Test void outOfStockDoesNotInsert() {
        assertFalse(service.seckillVoucher(2L).getSuccess());
        verify(orders, never()).insert(any());
    }
    @Test void idIsExactEvenBeyondJavascriptIntegerRange() {
        when(stock.reserve(2L)).thenReturn(1);
        when(ids.nextID("order")).thenReturn(9007199254740993L);
        when(orders.insert(any())).thenReturn(1);
        Result res = service.seckillVoucher(2L);
        assertEquals("9007199254740993", res.getData());
        verify(orders).insert(argThat(o -> o.getId() == 9007199254740993L
                && o.getUserId() == 7 && o.getVoucherId() == 2));
    }
    @Test void failedInsertThrowsForRollback() {
        when(stock.reserve(2L)).thenReturn(1);
        assertThrows(IllegalStateException.class, () -> service.seckillVoucher(2L));
    }
}
