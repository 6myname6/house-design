package com.housedesign.Service;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import com.housedesign.dto.response.FollowNotificationResponse;
import com.housedesign.dto.response.FollowStatusResponse;
import com.housedesign.dto.response.FriendResponse;
import com.housedesign.dto.response.PageResult;
import com.housedesign.dto.response.UserProfileResponse;
import com.housedesign.dto.response.UserSummaryResponse;

/**
 * 关注、好友与关注通知服务。
 *
 * <p>好友关系由双向关注自动派生（A→B 与 B→A 同时存在即好友），不单独建好友表；
 * 关注通知复用 t_follow.is_read 标记；关注动态红点按「关注时间 + 已读时间」实时统计。</p>
 */
public interface FollowService {

    /**
     * 查询指定用户的公开主页及与当前登录用户的关系状态。
     *
     * @param userId 目标用户 ID
     * @return 公开主页信息（不含邮箱、密码等敏感字段）
     */
    UserProfileResponse getProfile(Long userId);

    /**
     * 当前用户关注目标用户；重复关注幂等。
     *
     * @param userId 被关注用户 ID
     * @return 最新关注状态、好友状态与目标用户粉丝数
     */
    FollowStatusResponse follow(Long userId);

    /**
     * 当前用户取消关注目标用户；未关注时幂等。
     *
     * @param userId 被取消关注的用户 ID
     * @return 关注状态恒为 false 的结果与目标用户最新粉丝数
     */
    FollowStatusResponse unfollow(Long userId);

    /**
     * 分页查询关注了目标用户的用户列表。
     *
     * @param userId 目标用户 ID
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @return 粉丝分页结果，含当前用户对每个条目的关注与好友态
     */
    PageResult<UserSummaryResponse> listFollowers(Long userId, int pageNum, int pageSize);

    /**
     * 分页查询目标用户关注的用户列表。
     *
     * @param userId 目标用户 ID
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @return 关注列表分页结果，含当前用户对每个条目的关注与好友态
     */
    PageResult<UserSummaryResponse> listFollowing(Long userId, int pageNum, int pageSize);

    /**
     * 判断两个用户是否互为好友（双向关注）。
     *
     * @param a 用户 A 的 ID
     * @param b 用户 B 的 ID
     * @return 双向关注时返回 true
     */
    boolean isFriend(Long a, Long b);

    /**
     * 批量筛出候选用户中与指定用户互为好友的用户 ID，用于列表页避免 N+1。
     *
     * @param userId 当前用户 ID
     * @param candidateIds 候选用户 ID 集合
     * @return 候选集合中与当前用户互为好友的用户 ID 集合
     */
    Set<Long> findFriendIds(Long userId, Collection<Long> candidateIds);

    /**
     * 查询指定用户关注的全部用户 ID，用于关注信息流按作者过滤帖子。
     *
     * @param userId 用户 ID
     * @return 该用户关注的用户 ID 列表
     */
    List<Long> listFollowingIds(Long userId);

    /**
     * 分页查询当前用户的全部好友（互关），附带私信未读与最后消息摘要。
     *
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @return 好友分页结果
     */
    PageResult<FriendResponse> listFriends(int pageNum, int pageSize);

    /**
     * 分页查询关注了当前用户的关注通知列表，并将当前用户的关注通知批量置为已读。
     *
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @return 关注通知分页结果
     */
    PageResult<FollowNotificationResponse> listFollowNotifications(int pageNum, int pageSize);

    /**
     * 统计当前用户尚未查看的关注通知数。
     *
     * @return 未读关注通知数
     */
    int countFollowUnread();

    /**
     * 统计当前用户关注流中的未读新帖数（小圈红点）。
     *
     * @return 未读新帖数
     */
    int countFeedUnread();

    /**
     * 记录当前用户进入关注信息流的时间，用于清零关注动态红点。
     */
    void markFeedRead();
}
