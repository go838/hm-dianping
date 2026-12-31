package com.hmdp.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RedissonConfig {
    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient(org.springframework.boot.autoconfigure.data.redis.RedisProperties redis) {
        Config config = new Config();
        org.redisson.config.SingleServerConfig server = config.useSingleServer()
                .setAddress("redis://" + redis.getHost() + ":" + redis.getPort());
        if (org.springframework.util.StringUtils.hasText(redis.getPassword())) server.setPassword(redis.getPassword());
        return Redisson.create(config);
    }
}
