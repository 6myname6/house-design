package com.housedesign.controller;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.housedesign.Service.FollowService;
import com.housedesign.Service.PostService;
import com.housedesign.Utils.Result;
import com.housedesign.dto.response.FollowStatusResponse;
import com.housedesign.dto.response.FriendResponse;
import com.housedesign.dto.response.PageResult;
import com.housedesign.dto.response.PostResponse;
import com.housedesign.dto.response.UserProfileResponse;
import com.housedesign.dto.response.UserSummaryResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 社交接口：用户公开主页、关注/取消关注、粉丝/关注列表、用户帖子与我的好友列表。
 */
@RequestMapping("/api/users")
@RequiredArgsConstructor
@RestController
@Slf4j
public class SocialController {

    /** 关注、好友与关系列表服务。 */
    private final FollowService followService;

    /** 帖子服务，用于查询指定用户的公开帖子。 */
    private final PostService postService;

    /**
     * 查询指定用户的公开主页信息及与当前登录用户的关系状态。
     *
     * @param userId 目标用户 ID
     * @return 用户公开主页
     */
    @GetMapping("/{userId}")
    public Result<UserProfileResponse> getUserProfile(@PathVariable Long userId) {
        return Result.success(followService.getProfile(userId));
    }

    /**
     * 当前用户关注目标用户；重复关注幂等。
     *
     * @param userId 被关注用户 ID
     * @return 最新关注状态、好友状态与目标用户粉丝数
     */
    @PostMapping("/{userId}/follow")
    public Result<FollowStatusResponse> followUser(@PathVariable Long userId) {
        return Result.success(followService.follow(userId));
    }

    /**
     * 当前用户取消关注目标用户；未关注时幂等，互关解除即好友解除。
     *
     * @param userId 被取消关注的用户 ID
     * @return 取消关注后的状态与目标用户最新粉丝数
     */
    @DeleteMapping("/{userId}/follow")
    public Result<FollowStatusResponse> unfollowUser(@PathVariable Long userId) {
        return Result.success(followService.unfollow(userId));
    }

    /**
     * 分页查询关注了目标用户的用户列表。
     *
     * @param userId 目标用户 ID
     * @param pageNum 页码，小于 1 时修正为 1
     * @param pageSize 每页条数，小于 1 时修正为 20，大于 50 时修正为 50
     * @return 粉丝分页列表
     */
    @GetMapping("/{userId}/followers")
    public Result<PageResult<UserSummaryResponse>> listFollowers(@PathVariable Long userId,
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        if (pageNum < 1) {
            pageNum = 1;
        }
        if (pageSize < 1) {
            pageSize = 20;
        }
        if (pageSize > 50) {
            pageSize = 50;
        }
        return Result.success(followService.listFollowers(userId, pageNum, pageSize));
    }

    /**
     * 分页查询目标用户关注的用户列表。
     *
     * @param userId 目标用户 ID
     * @param pageNum 页码，小于 1 时修正为 1
     * @param pageSize 每页条数，小于 1 时修正为 20，大于 50 时修正为 50
     * @return 关注分页列表
     */
    @GetMapping("/{userId}/following")
    public Result<PageResult<UserSummaryResponse>> listFollowing(@PathVariable Long userId,
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        if (pageNum < 1) {
            pageNum = 1;
        }
        if (pageSize < 1) {
            pageSize = 20;
        }
        if (pageSize > 50) {
            pageSize = 50;
        }
        return Result.success(followService.listFollowing(userId, pageNum, pageSize));
    }

    /**
     * 分页查询指定用户发布的公开帖子，按发布时间倒序。
     *
     * @param userId 目标用户 ID
     * @param pageNum 页码，小于 1 时修正为 1
     * @param pageSize 每页条数，小于 1 时修正为 20，大于 50 时修正为 50
     * @return 帖子分页列表
     */
    @GetMapping("/{userId}/posts")
    public Result<PageResult<PostResponse>> listUserPosts(@PathVariable Long userId,
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        if (pageNum < 1) {
            pageNum = 1;
        }
        if (pageSize < 1) {
            pageSize = 20;
        }
        if (pageSize > 50) {
            pageSize = 50;
        }
        return Result.success(postService.listPostsByUser(userId, pageNum, pageSize));
    }

    /**
     * 分页查询当前用户的全部好友（互关），附带私信未读与最后消息摘要。
     *
     * @param pageNum 页码，小于 1 时修正为 1
     * @param pageSize 每页条数，小于 1 时修正为 20，大于 50 时修正为 50
     * @return 好友分页列表
     */
    @GetMapping("/me/friends")
    public Result<PageResult<FriendResponse>> listFriends(
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        if (pageNum < 1) {
            pageNum = 1;
        }
        if (pageSize < 1) {
            pageSize = 20;
        }
        if (pageSize > 50) {
            pageSize = 50;
        }
        return Result.success(followService.listFriends(pageNum, pageSize));
    }
}
