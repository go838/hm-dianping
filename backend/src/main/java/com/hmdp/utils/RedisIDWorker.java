package com.hmdp.utils;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

//全局ID生成器
@Component
public class RedisIDWorker {
    /*
    * 开始时间戳
    * */
    private static final long BEGIN_TIMESTAmp=1640995200;
    /*
    * 序列号的位数
    * */
    private static final int COUNt_BITS = 32;
    private StringRedisTemplate stringRedisTemplate;

    public RedisIDWorker(StringRedisTemplate stringRedisTemplate){
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public long nextID(String keyprefix){
        //1.生成时间戳
        LocalDateTime now = LocalDateTime.now();
        long toEpochSecondd = now.toEpochSecond(ZoneOffset.UTC);
        long timestamp = toEpochSecondd - BEGIN_TIMESTAmp;
        //2.生成序列号
        //2.1获取当前日期，精确到天
        String date=now.format(DateTimeFormatter.ofPattern("yyyy:MM:dd"));
        //2.2自增长
        Long count = stringRedisTemplate.opsForValue().increment("icr:" + keyprefix + ":" + date);
        //3.拼接并返回
        return timestamp << COUNt_BITS | count;
    }
//    public static void main(String[] agrs){
//        LocalDateTime localDateTime = LocalDateTime.of(2022, 1, 1, 0, 0, 0);
//        long second = localDateTime.toEpochSecond(ZoneOffset.UTC);
//        System.out.println(second);
//    }
}
