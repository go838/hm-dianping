package com.hmdp.utils;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.support.collections.DefaultRedisList;

import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class SimpleRedisLock implements ILock{
    private  String name;
    private StringRedisTemplate stringRedisTemplate;
    private static final String kEY_PREFIX = "lock:";
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT;
    static {
        UNLOCK_SCRIPT = new DefaultRedisScript<>();
        UNLOCK_SCRIPT.setLocation(new ClassPathResource("unlock.lua"));
        UNLOCK_SCRIPT.setResultType(Long.class);
    }    //在分布式集群的部署下，多台tomact服务器中的jvm线程id可以重复所以需要uuid作为前缀
    private static final String uuid = UUID.randomUUID().toString().replace("-","")+"-";
    public SimpleRedisLock(String name, StringRedisTemplate stringRedisTemplate){
        this.stringRedisTemplate=stringRedisTemplate;
        this.name=name;
    }
    @Override
    public boolean tryLock(long timeoutSec) {
        // 获取线程标识
        String threadId = uuid + Thread.currentThread().getId();
        // 获取锁
        Boolean success = stringRedisTemplate.opsForValue()
                .setIfAbsent(kEY_PREFIX + name, threadId, timeoutSec, TimeUnit.SECONDS);
        return Boolean.TRUE.equals(success);
    }
    @Override
    public void unlock(){
        //调用lua脚本
        stringRedisTemplate.execute(
                UNLOCK_SCRIPT,
                Collections.singletonList(kEY_PREFIX + name),
                uuid + Thread.currentThread().getId()
        );
    }

    /*
     @Override
    public void unlock() {
        String threadId = uuid + Thread.currentThread().getId();
        String value = stringRedisTemplate.opsForValue().get(threadId);
        if(threadId.equals(value)){
            stringRedisTemplate.delete(kEY_PREFIX+name);
        }

    }
     */
}
