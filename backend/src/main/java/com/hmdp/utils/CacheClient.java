package com.hmdp.utils;

import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.hmdp.entity.Shop;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static com.hmdp.utils.RedisConstants.*;

@Slf4j
@Component
public class CacheClient {
    private static final ExecutorService CACHE_REBUILD_EXECUTOR = Executors.newFixedThreadPool(10);
    private static final String LOCK_SHOP_KEY = "lock:shop:";

    private final StringRedisTemplate stringRedisTemplate;

    //构造注入，这个写法没问题，Spring支持
    public CacheClient(StringRedisTemplate stringRedisTemplate){
        this.stringRedisTemplate=stringRedisTemplate;
    }

    public void set(String key, Object value, Long time, TimeUnit unit){
        stringRedisTemplate.opsForValue().set(key, JSONUtil.toJsonStr(value),time,unit);
    }

    // 存入带逻辑过期的RedisData
    public void setLuoji(String key, Object value, Long time, TimeUnit unit){
        RedisData redisData = new RedisData();
        redisData.setData(value);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(unit.toSeconds(time)));
        stringRedisTemplate.opsForValue().set(key,JSONUtil.toJsonStr(redisData));
    }

    //【逻辑过期】缓存重建（你之前名字写错，不是互斥锁！）
    public  <T,ID> T queryWithLogicExpire(String keyPrefix, ID id, Class<T> type, Function<ID, T> dbFallback, Long time, TimeUnit unit) throws InterruptedException {
        String key=keyPrefix+id;
        //1.根据id查询redis
        String shopRedis = stringRedisTemplate.opsForValue().get(key);
        if (shopRedis == null) {
            T value = dbFallback.apply(id);
            if (value == null) {
                stringRedisTemplate.opsForValue().set(key, "", 2, TimeUnit.MINUTES);
            } else {
                setLuoji(key, value, time, unit);
            }
            return value;
        }
        if (shopRedis.isEmpty()) return null;
        // 缓存命中，解析RedisData
        RedisData redisData = JSONUtil.toBean(shopRedis,RedisData.class);
        T shop = JSONUtil.toBean((JSONObject) redisData.getData(),type);
        LocalDateTime expireTime = redisData.getExpireTime();
        //5.判断是否过期
        if(expireTime.isAfter(LocalDateTime.now())){
            //未过期，直接返回店铺信息
            return shop;
        }
        //已过期，缓存重建
        String lockKey=LOCK_SHOP_KEY+id;
        boolean isLock=tryLock(lockKey);
        if(isLock){
            // ✅ 拿到锁后，二次查询redis，防止重复重建
            shopRedis = stringRedisTemplate.opsForValue().get(key);
            if (StrUtil.isNotBlank(shopRedis)){
                RedisData newRedisData = JSONUtil.toBean(shopRedis,RedisData.class);
                LocalDateTime newExpire = newRedisData.getExpireTime();
                if(newExpire.isAfter(LocalDateTime.now())){
                    unlock(lockKey);
                    return JSONUtil.toBean((JSONObject) newRedisData.getData(),type);
                }
            }
            // 开启独立线程异步重建缓存
            CACHE_REBUILD_EXECUTOR.submit(()->{
                try {
                    // 查询数据库
                    T r1=dbFallback.apply(id);
                    //写入redis（逻辑过期）
                    if (r1 == null) stringRedisTemplate.delete(key);
                    else this.setLuoji(key,r1,time,unit);
                }catch(Exception e){
                    log.error("缓存重建异常",e);
                }finally {
                    //释放锁
                    unlock(lockKey);
                }
            });
        }
        // 返回过期的旧数据
        return shop;
    }

    private boolean tryLock(String key){
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(key,"1",10,TimeUnit.SECONDS);
        return Boolean.TRUE.equals(flag);
    }

    private void unlock(String key){
        stringRedisTemplate.delete(key);
    }
}

