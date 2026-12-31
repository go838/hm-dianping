package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.core.util.BooleanUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.entity.Shop;
import com.hmdp.mapper.ShopMapper;
import com.hmdp.service.IShopService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.CacheClient;
import com.hmdp.utils.RedisData;
import com.hmdp.utils.SystemConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.GeoOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.hmdp.utils.Cuowu.SHOP_ERROR;
import static com.hmdp.utils.RedisConstants.*;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class ShopServiceImpl extends ServiceImpl<ShopMapper, Shop> implements IShopService {
    private static final ExecutorService CACHE_REBUILD_EXECUTOR = Executors.newFixedThreadPool(10);
    @Autowired
    private StringRedisTemplate stringRedisTemplate;
    @Autowired
    private CacheClient cacheClient;

    public Result queryByID(Long id) throws InterruptedException {
        //互斥锁解决缓存击穿
        Shop shop = cacheClient.queryWithLogicExpire(CACHE_SHOP_KEY,id,Shop.class,this::getById,CACHE_SHOP_TTL,TimeUnit.MINUTES);
        //逻辑过期解决缓存击穿
        //Shop shop=(Shop) queryWithLoginMutex(id);
        if(shop==null){
            return  Result.fail("未查询到该商铺");
        }
        //返回
        /*Shop byId = getById(id);
        RedisData redisData = new RedisData();
        redisData.setData(byId);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(TimeUnit.MINUTES.toSeconds(CACHE_SHOP_TTL)));
        stringRedisTemplate.opsForValue().set(CACHE_SHOP_KEY+id,JSONUtil.toJsonStr(redisData));*/
        return Result.ok(shop);
    }
    public Object queryWithMutex(Long id) throws InterruptedException {
        String key=CACHE_SHOP_KEY+id;
        //1.根据id查询redis,判断缓存是否命中
        Map<Object, Object> shop= stringRedisTemplate.opsForHash().entries(key);
        if(!shop.isEmpty()){
            if("null".equals(shop.get("id"))){
                //识别空标记，直接返回失败，不去查数据库
                return SHOP_ERROR;
            }
            //2.存在，直接返回
            return shop;
        }
        //3.实现缓存重建
        //3.1获取互斥锁
        String lockKey = LOCK_SHOP_KEY+id;
        boolean  isLock = tryLock(lockKey);
        //3.2判断是否获取成功
        if(!isLock){
            //3.3失败,则休眠并重试
            Thread.sleep(50);
            return queryWithMutex(id);
        }
        //3.4成功,根据id查询数据库
        Shop shopentity = getById(id);
        if(shopentity==null){
            HashMap<String,Object> nullMap = new HashMap<>();
            nullMap.put("id","null");
            //将空值写入redis
            stringRedisTemplate.opsForHash().putAll(key,nullMap);
            stringRedisTemplate.expire(key,CACHE_NULL_TTL,TimeUnit.MINUTES);
            //4.不存在，返回错误
            return SHOP_ERROR;
        }
        //5.存在，写入redis
        Map<String, Object> stringObjectMap = BeanUtil.beanToMap(shopentity, new HashMap<>(),
                CopyOptions.create()
                        .setIgnoreNullValue(true)
                        .setFieldValueEditor((fieldName, fieldValue) -> {
                            if(fieldValue == null){
                                return null;
                            }
                            return fieldValue.toString();
                        }));

        stringRedisTemplate.opsForHash().putAll(key,stringObjectMap);
        //设置redis过期时间
        stringRedisTemplate.expire(key,CACHE_SHOP_TTL,TimeUnit.MINUTES);
        //7.释放互斥锁
        unlock(lockKey);
        //6.返回
        return shopentity;
    }
    //设置互斥锁
    private boolean tryLock(String key){
        Boolean flag = stringRedisTemplate.opsForValue().setIfAbsent(key, "1", LOCK_SHOP_TTL, TimeUnit.SECONDS);
        return BooleanUtil.isTrue(flag);
    }
    //删除互斥锁
    private void unlock(String key){
        stringRedisTemplate.delete(key);
    }
    //逻辑过期时间
    public void saveShop2Redis(Long id,Long expireSeconds){
        //1.查询店铺数据
        Shop shop = getById(id);
        //2.封装逻辑过期时间
        RedisData redisData = new RedisData();
        redisData.setData(shop);
        redisData.setExpireTime(LocalDateTime.now().plusSeconds(expireSeconds));
        //3.写入redis
        stringRedisTemplate.opsForValue().set(CACHE_SHOP_KEY+id, JSONUtil.toJsonStr(redisData));
    }
    //设置逻辑过期
    public Object queryWithLoginMutex(Long id) throws InterruptedException {
        String key=CACHE_SHOP_KEY+id;
        //1.根据id查询redis,判断缓存是否命中
        String shopJson = stringRedisTemplate.opsForValue().get(key);
        if(StrUtil.isBlank(shopJson)){
            //2.存在，直接返回
            return shopJson;
        }
        //4.命中,需要先把json反序列化为对象
        RedisData redisData = JSONUtil.toBean(shopJson,RedisData.class);
        Shop shop = JSONUtil.toBean((JSONObject) redisData.getData(),Shop.class);
        LocalDateTime expireTime = redisData.getExpireTime();
        //5.判断是否过期
        if(expireTime.isAfter(LocalDateTime.now())){
            //5.1未过期，直接返回店铺信息
            return shop;
        }
        //5.2已过期，需要缓存重建
        //6.缓存重建
        //6.1获取互斥锁
        String lockKey=LOCK_SHOP_KEY+id;
        boolean isLock=tryLock(lockKey);
        //6.2判断是否获取互斥锁
        if(isLock){
            //6.3成功，开启独立线程
            CACHE_REBUILD_EXECUTOR.submit(()->{
                try {
                    //重建缓存
                    this.saveShop2Redis(id,20L);
                }catch(Exception e){
                    throw new RuntimeException(e);
                }finally {
                    //释放锁
                    unlock(lockKey);
                }
            });
        }
        //6.4失败，返回店铺信息
        return shop;
    }
    @Transactional
    public Result update(Shop shop) {
        Long id= shop.getId();
        if (id == null){
            return Result.fail("商铺id不能为空");
        }
        //1.更新数据库
        if (!updateById(shop)) return Result.fail("商铺不存在");
        //2.删除缓存
        stringRedisTemplate.delete(CACHE_SHOP_KEY+id);
        return Result.ok();
    }

    @Override
    public Result queryShopByTypt(Integer typeId, Integer current, Double x, Double y) {
        //1.判断是否需要根据坐标查询
        if (current == null || current < 1 || current > 10000) return Result.fail("页码无效");
        if(x == null || y == null || !Boolean.TRUE.equals(stringRedisTemplate.hasKey(SHOP_GEO_KEY + typeId))){
            // 根据类型分页查询
            Page<Shop> page = query()
                    .eq("type_id", typeId)
                    .page(new Page<>(current, SystemConstants.DEFAULT_PAGE_SIZE));
            // 返回数据
            return Result.ok(page.getRecords());
        }
        //2.计算分页参数
        int from = (current-1)*SystemConstants.DEFAULT_PAGE_SIZE;
        int end = current*SystemConstants.DEFAULT_PAGE_SIZE;
        //3.查询redis,按照距离排序,分页.结果:shopID，distance
        String key = SHOP_GEO_KEY+typeId;
        GeoResults<RedisGeoCommands.GeoLocation<String>> results = stringRedisTemplate.opsForGeo().search(
                key,
                GeoReference.fromCoordinate(x, y),
                new Distance(5000),
                RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().sortAscending().limit(end)
        );
        // 4.解析出id
        if (results == null || results.getContent().size() <= from) {
            return Result.ok(Collections.emptyList());
        }
        List<GeoResult<RedisGeoCommands.GeoLocation<String>>> list = results.getContent();
        // 4.1.截取 from ~ end的部分
        List<Long> ids = new ArrayList<>(list.size());
        Map<String, Distance> distanceMap = new HashMap<>(list.size());
        list.stream().skip(from).forEach(result -> {
            // 4.2.获取店铺id
            String shopIdStr = result.getContent().getName();
            ids.add(Long.valueOf(shopIdStr));
            // 4.3.获取距离
            Distance distance = result.getDistance();
            distanceMap.put(shopIdStr, distance);
        });
        // 5.根据id查询Shop
        String idStr = StrUtil.join(",", ids);
        List<Shop> shops = query().in("id", ids).last("ORDER BY FIELD(id," + idStr + ")").list();
        for(Shop shop:shops) {
           shop.setDistance(distanceMap.get(shop.getId().toString()).getValue());
        }
        //6.返回
        return Result.ok(shops);
    }

}
