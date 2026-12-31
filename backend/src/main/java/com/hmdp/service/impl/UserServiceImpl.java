package com.hmdp.service.impl;

import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.core.util.RandomUtil;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.dto.LoginFormDTO;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.User;
import com.hmdp.mapper.UserMapper;
import com.hmdp.service.IUserService;
import com.hmdp.utils.RegexUtils;
import com.hmdp.utils.UserHolder;
import lombok.extern.slf4j.Slf4j;

import cn.hutool.core.bean.BeanUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.servlet.http.HttpSession;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static com.hmdp.utils.Cuowu.CODE_ERROR;
import static com.hmdp.utils.Cuowu.PHONE_ERROR;
import static com.hmdp.utils.RedisConstants.*;
import static com.hmdp.utils.SystemConstants.USER_NICK_NAME_PREFIX;
import static org.springframework.beans.BeanUtils.copyProperties;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Slf4j
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    public Result sendCode(String phone, HttpSession session) {
        //1.校验手机号
        if(RegexUtils.isPhoneInvalid(phone)){
            //2.如果不符合，返回错误信息
            return  Result.fail(PHONE_ERROR);
        }
        //3.符合，生成验证码
        if (!Boolean.TRUE.equals(stringRedisTemplate.opsForValue().setIfAbsent(
                "login:cooldown:" + phone, "1", 60, TimeUnit.SECONDS))) {
            return Result.fail("请稍后再获取验证码");
        }
        String code = String.format(Locale.ROOT, "%06d", new java.security.SecureRandom().nextInt(1000000));
        //4.保存验证码到redis
        stringRedisTemplate.opsForValue().set(LOGIN_CODE_KEY+phone,code,LOGIN_CODE_TTL , TimeUnit.MINUTES);
        //5.发送验证码
        log.debug("验证码发送成功,:{}",code);
        return Result.ok();
    }


    public Result login(LoginFormDTO loginForm, HttpSession session) {
        //1.校验手机号
        String phone=loginForm.getPhone();
        if(RegexUtils.isPhoneInvalid(phone)){
            //2.如果不符合，返回错误信息
            return  Result.fail(PHONE_ERROR);
        }
        //2.校验验证码
        String code = loginForm.getCode();
        if (code == null || !code.matches("[0-9]{6}")) return Result.fail(CODE_ERROR);
        // 校验和消费验证码在同一次 Redis 操作内完成
        String script = "local v = redis.call('get', KEYS[1]); if not v then return 0 end; " +
                "if redis.call('incr', KEYS[2]) == 1 then redis.call('expire', KEYS[2], 60) end; " +
                "if tonumber(redis.call('get', KEYS[2])) > 5 or v ~= ARGV[1] then return 0 end; " +
                "redis.call('del', KEYS[1], KEYS[2]); return 1";
        Long verified = stringRedisTemplate.execute(
                new org.springframework.data.redis.core.script.DefaultRedisScript<>(script, Long.class),
                Arrays.asList(LOGIN_CODE_KEY + phone, "login:attempts:" + phone), code);
        if (!Long.valueOf(1).equals(verified)) return Result.fail(CODE_ERROR);
        User user = query().eq("phone", phone).one();
        if(user==null){
            //6.不存在，创建新用户并保存
            user = createUserWithPhone(phone);
        }
        //7.保存用户信息到redis中
        //7.1随机生成token，作为登录令牌
        String token = UUID.randomUUID().toString();
        //7.2将User对象转换为Hash存储
        UserDTO userDTO = BeanUtil.copyProperties(user,UserDTO.class);
        //7.3使用hutool工具类将value值转换成string
        Map<String, Object> userMap = BeanUtil.beanToMap(userDTO,new HashMap<>(),
                CopyOptions.create()
                        .setIgnoreNullValue(true)
                        .setFieldValueEditor((fieldName,fieldValue)->fieldValue.toString()));
        //7.4存储
        String tokenKey=LOGIN_USER_KEY + token;
        stringRedisTemplate.opsForHash().putAll(tokenKey,userMap);
        //7.5 设置token有效期
        stringRedisTemplate.expire(tokenKey,LOGIN_USER_TTL,TimeUnit.MINUTES);
        //8.返回token
        return Result.ok(token);
    }

    @Override
    public Result sign() {
        //1.获取当前登录的用户
        UserDTO user = UserHolder.getUser();
        if(user==null){
            return Result.fail("用户未登录");
        }
        Long userId = user.getId();
        // 2. 获取日期
        LocalDateTime now = LocalDateTime.now();
        // 3. 拼接key
        String keySuffix = now.format(DateTimeFormatter.ofPattern(":yyyyMM"));
        String key = USER_SIGN_KEY + userId + keySuffix;
        // 4. 获取今天是本月的第几天
        int dayOfMonth = now.getDayOfMonth();
        // 5. 写入Redis SETBIT key offset 1
        stringRedisTemplate.opsForValue().setBit(key, dayOfMonth - 1, true);
        return Result.ok();
    }

    @Override
    public Result SignCount() {
        //1.获取当前用户何日期
        // 1.获取当前用户、时间，拼接key
        Long userId = UserHolder.getUser().getId();
        LocalDateTime now = LocalDateTime.now();
        String keySuffix = now.format(DateTimeFormatter.ofPattern(":yyyyMM"));
        String key = USER_SIGN_KEY + userId + keySuffix;
        int dayOfMonth = now.getDayOfMonth();
        //2.获取本月的签到数据
        BitFieldSubCommands commands = BitFieldSubCommands.create()
                .get(BitFieldSubCommands.BitFieldType.unsigned(dayOfMonth)).valueAt(0);
        List<Long> resultList = stringRedisTemplate.opsForValue().bitField(key, commands);
        return Result.ok(streak(resultList == null || resultList.isEmpty() ? null : resultList.get(0)));
    }

    static int streak(Long bits) {
        if (bits == null) return 0;
        int days = 0;
        while ((bits & 1L) != 0) {
            days++;
            bits >>>= 1;
        }
        return days;
    }

    private User createUserWithPhone(String phone) {
        //1.创建用户,使用UUID生成随机用户名
        User user=new User().setPhone(phone).setNickName(USER_NICK_NAME_PREFIX+UUID.randomUUID().toString().replace("-","").substring(0,12));
        //2.保存用户到数据库中
        save(user);
        return user;
    }
}
