package com.housedesign.Service.impl;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.housedesign.Service.FeedService;
import com.housedesign.Service.FollowService;
import com.housedesign.Service.LikeCounterService;
import com.housedesign.Utils.UserContext;
import com.housedesign.common.FeedConstants;
import com.housedesign.common.FeedCursorCodec;
import com.housedesign.config.FeedProperties;
import com.housedesign.dto.response.FeedPageResult;
import com.housedesign.dto.response.PostResponse;
import com.housedesign.entity.Post;
import com.housedesign.entity.User;
import com.housedesign.mapper.FollowMapper;
import com.housedesign.mapper.PostMapper;
import com.housedesign.mapper.UserMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 关注信息流服务实现（C-13）。
 *
 * <p>推模式读取 Redis ZSet 收件箱（feed:inbox:{userId}，score=发布时间毫秒），
 * 按 (score, postId) 倒序做游标分页并回表过滤已删除帖子；Redis 不可用时回退既有
 * 数据库关注流查询，保证功能可用。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FeedServiceImpl implements FeedService {

    /** 帖子表 Mapper，用于回表装配帖子与过滤已删除帖子。 */
    private final PostMapper postMapper;
    /** 用户表 Mapper，用于批量补全作者昵称头像。 */
    private final UserMapper userMapper;
    /** 点赞计数服务，用于批量读取帖子实时点赞数与当前用户点赞状态。 */
    private final LikeCounterService likeCounterService;
    /** 关注服务，用于首次加载推进已读水位与数据库降级时查询关注列表。 */
    private final FollowService followService;
    /** 关注关系 Mapper，用于读扩散作者集合缓存缺失时从数据库重建。 */
    private final FollowMapper followMapper;
    /** Redis 模板，用于读取推模式收件箱 ZSet 与拉取作者集合。 */
    private final StringRedisTemplate stringRedisTemplate;
    /** Feed 配置，提供推/拉分发阈值。 */
    private final FeedProperties feedProperties;

    /** 应用时区：与 MySQL serverTimezone=Asia/Shanghai 对齐，用于 LocalDateTime 与毫秒时间戳互转。 */
    private static final ZoneId APP_ZONE = ZoneId.of("Asia/Shanghai");

    /**
     * 收件箱条目：帖子 ID 与发布时间毫秒（ZSet score）。
     *
     * @param postId 帖子 ID
     * @param score 发布时间毫秒
     */
    private record InboxEntry(long postId, long score) {
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public FeedPageResult<PostResponse> followingFeed(String cursor, int pageSize) {
        Long me = UserContext.getUserId();
        boolean firstPage = cursor == null || cursor.isBlank();
        FeedCursorCodec.Cursor cursorObj = firstPage ? null : FeedCursorCodec.decode(cursor);
        if (firstPage) {
            // 仅首次加载推进已读水位，带游标翻页不改水位
            followService.markFeedRead();
        }
        try {
            return readFromInbox(me, cursorObj, pageSize);
        } catch (DataAccessException e) {
            log.warn("关注流读取 Redis 异常，降级数据库查询：userId={}, error={}", me, e.getMessage());
            return fallbackFromDb(me, cursorObj, pageSize);
        }
    }

    /**
     * 读取关注流一页：合并推模式收件箱与超大 V 读扩散帖子。
     *
     * <p>推模式取 feed:inbox:{userId} 全部成员（容量上限默认 1000，内存按 (score 倒序, postId 倒序)
     * 严格排序，避免同秒帖子因 ZSet 同分字典序与数值序不一致导致游标错乱）；读扩散按
     * feed:pull_authors:{userId} 查询 delivery_mode=1 的帖子（走 idx_user_mode_created）。
     * 两路按 postId 去重后统一排序、截取 pageSize 并计算 nextCursor/hasMore。</p>
     *
     * @param userId 当前用户 ID
     * @param cursor 游标；null 表示首次加载
     * @param pageSize 每页条数
     * @return 游标分页结果
     */
    private FeedPageResult<PostResponse> readFromInbox(Long userId, FeedCursorCodec.Cursor cursor, int pageSize) {
        Map<Long, InboxEntry> merged = new LinkedHashMap<>();
        // 1. 推模式收件箱
        String inboxKey = FeedConstants.FEED_INBOX_PREFIX + userId;
        Set<ZSetOperations.TypedTuple<String>> tuples = stringRedisTemplate.opsForZSet().rangeWithScores(inboxKey, 0, -1);
        if (tuples != null) {
            for (ZSetOperations.TypedTuple<String> tuple : tuples) {
                if (tuple.getValue() == null || tuple.getScore() == null) {
                    continue;
                }
                long postId = Long.parseLong(tuple.getValue());
                long score = tuple.getScore().longValue();
                if (matchesCursor(score, postId, cursor)) {
                    merged.putIfAbsent(postId, new InboxEntry(postId, score));
                }
            }
        }
        // 2. 拉模式（超大 V 读扩散）：仅查询 delivery_mode=1 的帖子，取 pageSize+1 供合并判断 hasMore
        List<Long> pullAuthors = loadPullAuthors(userId);
        if (!pullAuthors.isEmpty()) {
            LambdaQueryWrapper<Post> wrapper = new LambdaQueryWrapper<Post>()
                    .in(Post::getUserId, pullAuthors)
                    .eq(Post::getDeliveryMode, FeedConstants.DELIVERY_MODE_PULL);
            if (cursor != null) {
                LocalDateTime cursorTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(cursor.score()), APP_ZONE);
                wrapper.and(w -> w.lt(Post::getCreatedAt, cursorTime)
                        .or(x -> x.eq(Post::getCreatedAt, cursorTime).lt(Post::getId, cursor.postId())));
            }
            wrapper.orderByDesc(Post::getCreatedAt).orderByDesc(Post::getId);
            wrapper.last("LIMIT " + (pageSize + 1));
            for (Post post : postMapper.selectList(wrapper)) {
                long score = toEpochMillis(post.getCreatedAt());
                if (matchesCursor(score, post.getId(), cursor)) {
                    merged.putIfAbsent(post.getId(), new InboxEntry(post.getId(), score));
                }
            }
        }
        if (merged.isEmpty()) {
            return new FeedPageResult<>(List.of(), null, false);
        }
        List<InboxEntry> sorted = new ArrayList<>(merged.values());
        sorted.sort(Comparator.comparingLong(InboxEntry::score).reversed()
                .thenComparing(Comparator.comparingLong(InboxEntry::postId).reversed()));
        boolean hasMore = sorted.size() > pageSize;
        List<InboxEntry> pageEntries = hasMore ? sorted.subList(0, pageSize) : sorted;
        List<Long> postIds = pageEntries.stream().map(InboxEntry::postId).toList();
        Map<Long, Post> postMap = postMapper.selectBatchIds(postIds).stream()
                .collect(Collectors.toMap(Post::getId, post -> post));
        // 按合并顺序回表过滤已删除帖子，保持时间线顺序
        List<Post> orderedPosts = new ArrayList<>(pageEntries.size());
        for (InboxEntry entry : pageEntries) {
            Post post = postMap.get(entry.postId());
            if (post != null) {
                orderedPosts.add(post);
            }
        }
        List<PostResponse> records = toResponses(orderedPosts, userId);
        InboxEntry last = pageEntries.get(pageEntries.size() - 1);
        String nextCursor = hasMore ? FeedCursorCodec.encode(last.score(), last.postId()) : null;
        return new FeedPageResult<>(records, nextCursor, hasMore);
    }

    /**
     * 判断帖子是否位于游标之后（按 score 倒序、同分 postId 倒序）。
     *
     * @param score 帖子发布时间毫秒
     * @param postId 帖子 ID
     * @param cursor 游标；null 表示首次加载
     * @return 位于游标之后返回 true
     */
    private boolean matchesCursor(long score, long postId, FeedCursorCodec.Cursor cursor) {
        return cursor == null
                || score < cursor.score()
                || (score == cursor.score() && postId < cursor.postId());
    }

    /**
     * 读取当前用户关注的读扩散（大 V）作者集合；缓存缺失时从数据库重建并写入缓存。
     *
     * <p>集合为空时写入哨兵成员 "0"，用于区分「已加载且为空」与「缓存缺失」，
     * 避免无大 V 关注的用户每次读取都回源数据库；读取时过滤哨兵。</p>
     *
     * @param userId 当前用户 ID
     * @return 读扩散作者 ID 列表
     */
    private List<Long> loadPullAuthors(Long userId) {
        String key = FeedConstants.FEED_PULL_AUTHORS_PREFIX + userId;
        Set<String> members = stringRedisTemplate.opsForSet().members(key);
        if (members != null && !members.isEmpty()) {
            return members.stream().filter(member -> !"0".equals(member)).map(Long::valueOf).toList();
        }
        List<Long> pullIds = new ArrayList<>(followMapper.selectPullAuthorIds(userId));
        pullIds.addAll(followMapper.selectBigVFolloweeIds(userId, feedProperties.getFanoutThreshold()));
        List<Long> distinct = pullIds.stream().distinct().toList();
        if (distinct.isEmpty()) {
            stringRedisTemplate.opsForSet().add(key, "0");
            return List.of();
        }
        stringRedisTemplate.opsForSet().add(key, distinct.stream().map(String::valueOf).toArray(String[]::new));
        return distinct;
    }

    /**
     * Redis 不可用时的数据库降级查询（沿用既有「关注列表 IN 查询 + 游标条件」语义）。
     *
     * @param userId 当前用户 ID
     * @param cursor 游标；null 表示首次加载
     * @param pageSize 每页条数
     * @return 游标分页结果
     */
    private FeedPageResult<PostResponse> fallbackFromDb(Long userId, FeedCursorCodec.Cursor cursor, int pageSize) {
        List<Long> followingIds = followService.listFollowingIds(userId);
        if (followingIds.isEmpty()) {
            return new FeedPageResult<>(List.of(), null, false);
        }
        LambdaQueryWrapper<Post> wrapper = new LambdaQueryWrapper<Post>()
                .in(Post::getUserId, followingIds);
        if (cursor != null) {
            LocalDateTime cursorTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(cursor.score()), APP_ZONE);
            wrapper.and(w -> w.lt(Post::getCreatedAt, cursorTime)
                    .or(x -> x.eq(Post::getCreatedAt, cursorTime).lt(Post::getId, cursor.postId())));
        }
        wrapper.orderByDesc(Post::getCreatedAt).orderByDesc(Post::getId);
        wrapper.last("LIMIT " + (pageSize + 1));
        List<Post> rows = postMapper.selectList(wrapper);
        boolean hasMore = rows.size() > pageSize;
        List<Post> pagePosts = hasMore ? rows.subList(0, pageSize) : rows;
        List<PostResponse> records = toResponses(pagePosts, userId);
        String nextCursor = null;
        if (hasMore && !pagePosts.isEmpty()) {
            Post last = pagePosts.get(pagePosts.size() - 1);
            nextCursor = FeedCursorCodec.encode(toEpochMillis(last.getCreatedAt()), last.getId());
        }
        return new FeedPageResult<>(records, nextCursor, hasMore);
    }

    /**
     * 批量把帖子装配为响应体：一次批量查作者、一次批量查当前用户点赞态，避免 N+1。
     *
     * @param posts 按时间线顺序排列的帖子
     * @param viewerId 当前登录用户 ID
     * @return 帖子响应列表
     */
    private List<PostResponse> toResponses(List<Post> posts, Long viewerId) {
        if (posts.isEmpty()) {
            return List.of();
        }
        Set<Long> authorIds = posts.stream().map(Post::getUserId).collect(Collectors.toSet());
        Map<Long, User> authorMap = userMapper.selectBatchIds(authorIds).stream()
                .collect(Collectors.toMap(User::getId, user -> user));
        List<Long> postIds = posts.stream().map(Post::getId).toList();
        // 点赞数与点赞状态优先读 Redis 缓存，缺失由 LikeCounterService 回源数据库
        Map<Long, Integer> likeCounts = likeCounterService.getLikeCounts(postIds);
        Set<Long> likedPostIds = likeCounterService.getLikedPostIds(viewerId, postIds);
        List<PostResponse> records = new ArrayList<>(posts.size());
        for (Post post : posts) {
            User author = authorMap.get(post.getUserId());
            if (author == null) {
                continue;
            }
            PostResponse resp = new PostResponse();
            resp.setId(post.getId());
            resp.setUserId(post.getUserId());
            resp.setAuthorName(author.getNickname());
            resp.setAuthorAvatar(author.getAvatar());
            resp.setContent(post.getContent());
            resp.setImages(post.getImages());
            resp.setLikeCount(likeCounts.getOrDefault(post.getId(),
                    post.getLikeCount() == null ? 0 : post.getLikeCount()));
            resp.setCommentCount(post.getCommentCount());
            resp.setLikedByMe(likedPostIds.contains(post.getId()));
            resp.setCreatedAt(post.getCreatedAt());
            resp.setComments(List.of());
            records.add(resp);
        }
        return records;
    }

    /**
     * 将秒级 LocalDateTime 转为毫秒时间戳（与 ZSet score 对齐）。
     *
     * @param time 发布时间
     * @return 毫秒时间戳；time 为 null 时返回 0
     */
    private long toEpochMillis(LocalDateTime time) {
        return time == null ? 0L : time.atZone(APP_ZONE).toInstant().toEpochMilli();
    }
}
