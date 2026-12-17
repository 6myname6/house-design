package com.housedesign.Service.impl;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.housedesign.Service.FollowService;
import com.housedesign.Utils.UserContext;
import com.housedesign.common.BusinessException;
import com.housedesign.dto.response.FollowNotificationResponse;
import com.housedesign.dto.response.FollowStatusResponse;
import com.housedesign.dto.response.FriendResponse;
import com.housedesign.dto.response.PageResult;
import com.housedesign.dto.response.UserProfileResponse;
import com.housedesign.dto.response.UserSummaryResponse;
import com.housedesign.entity.Conversation;
import com.housedesign.entity.Follow;
import com.housedesign.entity.FollowFeedRead;
import com.housedesign.entity.Post;
import com.housedesign.entity.User;
import com.housedesign.mapper.ConversationMapper;
import com.housedesign.mapper.FollowFeedReadMapper;
import com.housedesign.mapper.FollowMapper;
import com.housedesign.mapper.PostMapper;
import com.housedesign.mapper.UserMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 关注、好友与关注通知业务实现。
 *
 * <p>用户身份统一取自登录上下文；关注/取关幂等由唯一索引与存在性检查保证；
 * 列表查询统一批量补用户信息与关系态，避免 N+1 查询。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FollowServiceImpl implements FollowService {

    /** 关注关系表 Mapper，同时承载关注通知未读标记。 */
    private final FollowMapper followMapper;
    /** 关注动态已读记录表 Mapper，用于小圈红点已读时间。 */
    private final FollowFeedReadMapper followFeedReadMapper;
    /** 用户表 Mapper，用于校验目标用户存在与批量补全昵称头像。 */
    private final UserMapper userMapper;
    /** 帖子表 Mapper，用于公开主页帖子数统计。 */
    private final PostMapper postMapper;
    /** 私信会话表 Mapper，用于好友列表附带最后消息与未读数。 */
    private final ConversationMapper conversationMapper;

    /**
     * 校验目标用户存在，不存在时抛出 404 业务异常。
     *
     * @param userId 目标用户 ID
     * @return 用户实体
     */
    private User requireUser(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }
        return user;
    }

    /**
     * 判断 followerId 是否已关注 followeeId。
     *
     * @param followerId 关注者用户 ID
     * @param followeeId 被关注者用户 ID
     * @return 存在关注记录时返回 true
     */
    private boolean existsFollow(Long followerId, Long followeeId) {
        return followMapper.selectCount(new LambdaQueryWrapper<Follow>()
                .eq(Follow::getFollowerId, followerId)
                .eq(Follow::getFolloweeId, followeeId)) > 0;
    }

    /**
     * 统计指定用户的粉丝数。
     *
     * @param userId 目标用户 ID
     * @return 关注该用户的人数
     */
    private int countFollowers(Long userId) {
        return Math.toIntExact(followMapper.selectCount(new LambdaQueryWrapper<Follow>()
                .eq(Follow::getFolloweeId, userId)));
    }

    /**
     * 从候选用户中筛出 followerId 已关注的用户 ID（一次 IN 查询）。
     *
     * @param followerId 关注者用户 ID
     * @param candidateIds 候选被关注者 ID 集合
     * @return 候选集合中被 followerId 关注的用户 ID
     */
    private Set<Long> findFollowingIds(Long followerId, Collection<Long> candidateIds) {
        if (candidateIds.isEmpty()) {
            return Set.of();
        }
        return followMapper.selectList(new LambdaQueryWrapper<Follow>()
                .select(Follow::getFolloweeId)
                .eq(Follow::getFollowerId, followerId)
                .in(Follow::getFolloweeId, candidateIds))
                .stream()
                .map(Follow::getFolloweeId)
                .collect(Collectors.toSet());
    }

    /**
     * 从候选用户中筛出已关注 followeeId 的用户 ID（一次 IN 查询）。
     *
     * @param followeeId 被关注者用户 ID
     * @param candidateIds 候选关注者 ID 集合
     * @return 候选集合中关注了 followeeId 的用户 ID
     */
    private Set<Long> findFollowerIds(Long followeeId, Collection<Long> candidateIds) {
        if (candidateIds.isEmpty()) {
            return Set.of();
        }
        return followMapper.selectList(new LambdaQueryWrapper<Follow>()
                .select(Follow::getFollowerId)
                .eq(Follow::getFolloweeId, followeeId)
                .in(Follow::getFollowerId, candidateIds))
                .stream()
                .map(Follow::getFollowerId)
                .collect(Collectors.toSet());
    }

    /**
     * 批量把用户 ID 列表装配为关系列表摘要，并补齐当前用户的关注/好友态。
     *
     * @param me 当前登录用户 ID
     * @param userIds 当前页用户 ID 列表（保持展示顺序）
     * @param total 符合条件的总记录数
     * @return 用户摘要分页结果
     */
    private PageResult<UserSummaryResponse> buildUserSummaries(Long me, List<Long> userIds, long total) {
        if (userIds.isEmpty()) {
            return new PageResult<>(total, List.of());
        }
        Map<Long, User> userMap = userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
        Set<Long> followingSet = findFollowingIds(me, userIds);
        Set<Long> followerSet = findFollowerIds(me, userIds);
        List<UserSummaryResponse> records = new ArrayList<>();
        for (Long id : userIds) {
            User user = userMap.get(id);
            if (user == null) {
                continue;
            }
            UserSummaryResponse resp = new UserSummaryResponse();
            resp.setId(user.getId());
            resp.setNickname(user.getNickname());
            resp.setAvatar(user.getAvatar());
            boolean following = followingSet.contains(id);
            resp.setFollowing(following);
            resp.setFriend(following && followerSet.contains(id));
            records.add(resp);
        }
        return new PageResult<>(total, records);
    }

    /**
     * 将可空未读数归一为非负整数。
     *
     * @param value 数据库未读计数
     * @return 空值按 0 处理
     */
    private int nvl(Integer value) {
        return value == null ? 0 : value;
    }

    /**
     * 批量加载当前用户与指定好友之间的会话，按好友用户 ID 建索引。
     *
     * @param me 当前用户 ID
     * @param peerIds 好友用户 ID 列表
     * @return 好友用户 ID → 会话记录（无会话的好友不在 Map 中）
     */
    private Map<Long, Conversation> loadConversations(Long me, List<Long> peerIds) {
        List<Long> greater = peerIds.stream().filter(id -> id > me).toList();
        List<Long> lower = peerIds.stream().filter(id -> id < me).toList();
        Map<Long, Conversation> result = new HashMap<>();
        if (!greater.isEmpty()) {
            conversationMapper.selectList(new LambdaQueryWrapper<Conversation>()
                    .eq(Conversation::getLowUserId, me)
                    .in(Conversation::getHighUserId, greater))
                    .forEach(c -> result.put(c.getHighUserId(), c));
        }
        if (!lower.isEmpty()) {
            conversationMapper.selectList(new LambdaQueryWrapper<Conversation>()
                    .eq(Conversation::getHighUserId, me)
                    .in(Conversation::getLowUserId, lower))
                    .forEach(c -> result.put(c.getLowUserId(), c));
        }
        return result;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public UserProfileResponse getProfile(Long userId) {
        Long me = UserContext.getUserId();
        User user = requireUser(userId);
        boolean self = me.equals(userId);
        boolean following = !self && existsFollow(me, userId);
        boolean followedBy = !self && existsFollow(userId, me);
        UserProfileResponse resp = new UserProfileResponse();
        resp.setId(user.getId());
        resp.setNickname(user.getNickname());
        resp.setAvatar(user.getAvatar());
        resp.setPostCount(Math.toIntExact(postMapper.selectCount(new LambdaQueryWrapper<Post>()
                .eq(Post::getUserId, userId))));
        resp.setFollowerCount(countFollowers(userId));
        resp.setFollowingCount(Math.toIntExact(followMapper.selectCount(new LambdaQueryWrapper<Follow>()
                .eq(Follow::getFollowerId, userId))));
        resp.setFollowing(following);
        resp.setFollowedBy(followedBy);
        resp.setFriend(following && followedBy);
        resp.setSelf(self);
        return resp;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public FollowStatusResponse follow(Long userId) {
        Long me = UserContext.getUserId();
        if (me.equals(userId)) {
            throw new BusinessException(400, "不能关注自己");
        }
        requireUser(userId);
        Follow follow = new Follow();
        follow.setFollowerId(me);
        follow.setFolloweeId(userId);
        follow.setIsRead(0);
        follow.setCreatedAt(LocalDateTime.now().withNano(0));
        try {
            followMapper.insert(follow);
            log.info("关注成功：followerId={}, followeeId={}", me, userId);
        } catch (DuplicateKeyException e) {
            // 唯一索引兜底：重复关注幂等，不新增记录也不重置关注通知已读状态
            log.debug("重复关注幂等：followerId={}, followeeId={}", me, userId);
        }
        boolean friend = existsFollow(userId, me);
        return new FollowStatusResponse(true, friend, countFollowers(userId));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public FollowStatusResponse unfollow(Long userId) {
        Long me = UserContext.getUserId();
        if (me.equals(userId)) {
            throw new BusinessException(400, "不能关注自己");
        }
        requireUser(userId);
        followMapper.delete(new LambdaQueryWrapper<Follow>()
                .eq(Follow::getFollowerId, me)
                .eq(Follow::getFolloweeId, userId));
        log.info("取消关注：followerId={}, followeeId={}", me, userId);
        return new FollowStatusResponse(false, false, countFollowers(userId));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageResult<UserSummaryResponse> listFollowers(Long userId, int pageNum, int pageSize) {
        Long me = UserContext.getUserId();
        requireUser(userId);
        Page<Follow> page = followMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Follow>()
                        .eq(Follow::getFolloweeId, userId)
                        .orderByDesc(Follow::getCreatedAt)
                        .orderByDesc(Follow::getId));
        List<Long> userIds = page.getRecords().stream().map(Follow::getFollowerId).toList();
        return buildUserSummaries(me, userIds, page.getTotal());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageResult<UserSummaryResponse> listFollowing(Long userId, int pageNum, int pageSize) {
        Long me = UserContext.getUserId();
        requireUser(userId);
        Page<Follow> page = followMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Follow>()
                        .eq(Follow::getFollowerId, userId)
                        .orderByDesc(Follow::getCreatedAt)
                        .orderByDesc(Follow::getId));
        List<Long> userIds = page.getRecords().stream().map(Follow::getFolloweeId).toList();
        return buildUserSummaries(me, userIds, page.getTotal());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isFriend(Long a, Long b) {
        if (a == null || b == null || a.equals(b)) {
            return false;
        }
        return existsFollow(a, b) && existsFollow(b, a);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Set<Long> findFriendIds(Long userId, Collection<Long> candidateIds) {
        if (candidateIds.isEmpty()) {
            return Set.of();
        }
        Set<Long> following = findFollowingIds(userId, candidateIds);
        if (following.isEmpty()) {
            return Set.of();
        }
        following.retainAll(findFollowerIds(userId, candidateIds));
        return following;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<Long> listFollowingIds(Long userId) {
        return followMapper.selectList(new LambdaQueryWrapper<Follow>()
                .select(Follow::getFolloweeId)
                .eq(Follow::getFollowerId, userId))
                .stream()
                .map(Follow::getFolloweeId)
                .toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageResult<FriendResponse> listFriends(int pageNum, int pageSize) {
        Long me = UserContext.getUserId();
        // 我关注的人 ∩ 关注了我的人 = 互关好友；子查询使用当前用户 ID（Long 拼接无注入风险）
        Page<Follow> page = followMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Follow>()
                        .eq(Follow::getFollowerId, me)
                        .inSql(Follow::getFolloweeId,
                                "SELECT follower_id FROM t_follow WHERE followee_id = " + me)
                        .orderByDesc(Follow::getCreatedAt)
                        .orderByDesc(Follow::getId));
        List<Long> friendIds = page.getRecords().stream().map(Follow::getFolloweeId).toList();
        if (friendIds.isEmpty()) {
            return new PageResult<>(page.getTotal(), List.of());
        }
        Map<Long, User> userMap = userMapper.selectBatchIds(friendIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
        Map<Long, Conversation> conversationMap = loadConversations(me, friendIds);
        List<FriendResponse> records = new ArrayList<>();
        for (Long friendId : friendIds) {
            User friend = userMap.get(friendId);
            if (friend == null) {
                continue;
            }
            FriendResponse resp = new FriendResponse();
            resp.setId(friend.getId());
            resp.setNickname(friend.getNickname());
            resp.setAvatar(friend.getAvatar());
            Conversation conversation = conversationMap.get(friendId);
            if (conversation == null) {
                resp.setUnreadCount(0);
            } else {
                resp.setUnreadCount(me.equals(conversation.getLowUserId())
                        ? nvl(conversation.getLowUnread())
                        : nvl(conversation.getHighUnread()));
                resp.setLastMessagePreview(conversation.getLastMessagePreview());
                resp.setLastMessageAt(conversation.getLastMessageAt());
            }
            records.add(resp);
        }
        return new PageResult<>(page.getTotal(), records);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageResult<FollowNotificationResponse> listFollowNotifications(int pageNum, int pageSize) {
        Long me = UserContext.getUserId();
        // 请求即批量置已读：返回后关注通知未读数清零
        followMapper.update(null, new LambdaUpdateWrapper<Follow>()
                .eq(Follow::getFolloweeId, me)
                .eq(Follow::getIsRead, 0)
                .set(Follow::getIsRead, 1));
        Page<Follow> page = followMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Follow>()
                        .eq(Follow::getFolloweeId, me)
                        .orderByDesc(Follow::getCreatedAt)
                        .orderByDesc(Follow::getId));
        List<Long> followerIds = page.getRecords().stream().map(Follow::getFollowerId).toList();
        if (followerIds.isEmpty()) {
            return new PageResult<>(page.getTotal(), List.of());
        }
        Map<Long, User> userMap = userMapper.selectBatchIds(followerIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
        Set<Long> followingSet = findFollowingIds(me, followerIds);
        List<FollowNotificationResponse> records = new ArrayList<>();
        for (Follow follow : page.getRecords()) {
            User follower = userMap.get(follow.getFollowerId());
            if (follower == null) {
                continue;
            }
            FollowNotificationResponse resp = new FollowNotificationResponse();
            resp.setUserId(follower.getId());
            resp.setNickname(follower.getNickname());
            resp.setAvatar(follower.getAvatar());
            resp.setFollowedAt(follow.getCreatedAt());
            boolean following = followingSet.contains(follower.getId());
            resp.setFollowing(following);
            // 通知列表中的用户均已关注当前用户，回关即形成互关好友
            resp.setFriend(following);
            records.add(resp);
        }
        return new PageResult<>(page.getTotal(), records);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int countFollowUnread() {
        return Math.toIntExact(followMapper.selectCount(new LambdaQueryWrapper<Follow>()
                .eq(Follow::getFolloweeId, UserContext.getUserId())
                .eq(Follow::getIsRead, 0)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int countFeedUnread() {
        return Math.toIntExact(followMapper.countFeedUnread(UserContext.getUserId()));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void markFeedRead() {
        Long me = UserContext.getUserId();
        LocalDateTime now = LocalDateTime.now().withNano(0);
        // 记录当前最大帖子 ID 作为同秒水位：本次读取之后发布的帖子 ID 必然更大
        long maxPostId = postMapper.selectMaxPostId();
        if (followFeedReadMapper.selectById(me) == null) {
            FollowFeedRead record = new FollowFeedRead();
            record.setUserId(me);
            record.setLastReadAt(now);
            record.setLastReadPostId(maxPostId);
            try {
                followFeedReadMapper.insert(record);
                return;
            } catch (DuplicateKeyException e) {
                // 并发首次进入：记录已存在，继续走下方更新
                log.debug("关注流已读记录并发创建：userId={}", me);
            }
        }
        followFeedReadMapper.update(null, new LambdaUpdateWrapper<FollowFeedRead>()
                .eq(FollowFeedRead::getUserId, me)
                .set(FollowFeedRead::getLastReadAt, now)
                .set(FollowFeedRead::getLastReadPostId, maxPostId));
    }
}
