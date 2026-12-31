package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.conditions.query.QueryChainWrapper;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Follow;
import com.hmdp.mapper.FollowMapper;
import com.hmdp.service.IFollowService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.utils.UserHolder;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@Service
public class FollowServiceImpl extends ServiceImpl<FollowMapper, Follow> implements IFollowService {
    @Resource
    private StringRedisTemplate stringRedisTemplate;
    private  static final String GUAN_ZHU="GUANGZHOU:";
    @Resource
    private UserServiceImpl userService;
    public Result follow(Long followUserId, Boolean isFollow) {
        //1.获取登录用户
        Long userid = UserHolder.getUser().getId();
        if (userid.equals(followUserId)) return Result.fail("不能关注自己");
        if (userService.getById(followUserId) == null) return Result.fail("用户不存在");
        //2.判断到底是关注还是取关
        if(isFollow){
            //2.1关注，新增数据
            Follow follow = new Follow();
            follow.setUserId(userid);
            follow.setFollowUserId(followUserId);
            boolean save;
            try {
                save = save(follow);
            } catch (org.springframework.dao.DuplicateKeyException alreadyFollowing) {
                save = true;
            }
            if(save){
                stringRedisTemplate.opsForSet().add(GUAN_ZHU+userid, followUserId.toString());
            }
        }else{
            //2.2取关，删除 delete from tb_follow where userid = ? and follow_user_id = ?
            boolean remove = remove(new QueryWrapper<Follow>()
                    .eq("user_id", userid)
                    .eq("follow_user_id", followUserId));
            if(remove){
                stringRedisTemplate.opsForSet().remove(GUAN_ZHU+userid,followUserId.toString());
            }

        }
        return Result.ok();
    }

    @Override
    public Result isFollow(Long followuserId) {
        //1.查询是否关注 select * from tb_follow where user_id = ? and follow_user_id = ?
        Long userid = UserHolder.getUser().getId();
        Integer count = query().eq("user_id", userid).eq("follow_user_id", followuserId).count();
        return Result.ok(count>0);
    }

    @Override
    public Result followCommon(Long id) {
        //1.获取当前用户
        Long userId = UserHolder.getUser().getId();
        String key = GUAN_ZHU+userId;
        //2.求交集
        String key2 = GUAN_ZHU +id;
        Set<String> intersect = stringRedisTemplate.opsForSet().intersect(key, key2);

        if (intersect == null || intersect.isEmpty()) return Result.ok(java.util.Collections.emptyList());
        List<Long> ids = intersect.stream().map(Long::valueOf).collect(Collectors.toList());
        // 4. 查询用户
        List<UserDTO> users = userService.listByIds(ids)
                .stream()
                .map(user -> BeanUtil.copyProperties(user, UserDTO.class))
                .collect(Collectors.toList());

        return Result.ok(users);
    }
}
