package com.hmdp.controller;


import com.hmdp.dto.Result;
import com.hmdp.service.impl.FollowServiceImpl;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;

/**
 * <p>
 *  前端控制器
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@RestController
@RequestMapping("/follow")
public class FollowController {
    @Resource
    private FollowServiceImpl followService;
    @PutMapping("/{id}/{isFollow}")
    public Result follow(@PathVariable("id") Long followUserId, @PathVariable Boolean isFollow){
         return followService.follow(followUserId,isFollow);
     }
    @GetMapping("/or/not/{id}")
    public Result isFollow(@PathVariable("id") Long followuserId){
        return followService.isFollow(followuserId);
    }
    @GetMapping("common/{id}")
    public  Result followCommons(@PathVariable Long id){
        return followService.followCommon(id);
    }
}
