package com.housedesign.Service.impl;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.housedesign.Service.FeedService;
import com.housedesign.Service.LikeCounterService;
import com.housedesign.Service.PostService;
import com.housedesign.Utils.UserContext;
import com.housedesign.common.BusinessException;
import com.housedesign.common.FeedConstants;
import com.housedesign.config.FeedProperties;
import com.housedesign.dto.request.CommentRequest;
import com.housedesign.dto.request.PostRequest;
import com.housedesign.dto.response.CommentResponse;
import com.housedesign.dto.response.FeedPageResult;
import com.housedesign.dto.response.LikeResult;
import com.housedesign.dto.response.PageResult;
import com.housedesign.dto.response.PostResponse;
import com.housedesign.entity.CommentLike;
import com.housedesign.entity.FeedOutbox;
import com.housedesign.entity.Follow;
import com.housedesign.entity.Post;
import com.housedesign.entity.PostComment;
import com.housedesign.entity.PostLike;
import com.housedesign.entity.User;
import com.housedesign.mapper.CommentLikeMapper;
import com.housedesign.mapper.FeedOutboxMapper;
import com.housedesign.mapper.FollowMapper;
import com.housedesign.mapper.PostCommentMapper;
import com.housedesign.mapper.PostLikeMapper;
import com.housedesign.mapper.PostMapper;
import com.housedesign.mapper.UserMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.transaction.annotation.Transactional;

/**
 * 社区帖子、评论与点赞业务实现。
 *
 * <p>用户身份统一取自登录上下文；删除、点赞切换等多表写入使用事务保证一致性。
 * 帖子列表批量查询当前用户点赞记录以避免 N+1，冗余计数通过原子 SQL 更新。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j

public class PostServiceImpl implements PostService {
    /** 帖子表 Mapper，同时维护帖子冗余点赞数和评论数。 */
    private final PostMapper postMapper;
    /** 用户表 Mapper，用于补充作者及被回复者信息。 */
    private final UserMapper userMapper;
    /** 帖子点赞关系 Mapper。 */
    private final PostLikeMapper postLikeMapper;
    /** 帖子评论与回复 Mapper。 */
    private final PostCommentMapper postCommentMapper;
    /** 评论点赞关系 Mapper。 */
    private final CommentLikeMapper commentLikeMapper;
    /** 关注信息流服务，负责推/拉结合读取与已读水位推进。 */
    private final FeedService feedService;
    /** 发帖扇出任务 Mapper，PUSH 模式发帖时同事务登记 outbox。 */
    private final FeedOutboxMapper outboxMapper;
    /** 关注关系 Mapper，用于发帖时统计作者粉丝数判定分发模式。 */
    private final FollowMapper followMapper;
    /** Feed 配置，提供推/拉分发阈值。 */
    private final FeedProperties feedProperties;
    /** 点赞计数服务：实时点赞切换、批量读取实时计数与点赞状态。 */
    private final LikeCounterService likeCounterService;

    /**
     * 将帖子实体转换为响应体。
     *
     * @param post 帖子实体及冗余计数
     * @param user 帖子作者
     * @param likeCount 实时点赞数，由调用方批量查询后传入
     * @param likedByMe 当前用户是否已点赞，由调用方批量查询后传入
     * @return 不包含评论列表的帖子响应
     */
    private PostResponse toResponse(Post post, User user, int likeCount, boolean likedByMe) {
        PostResponse postResponse = new PostResponse();
        postResponse.setAuthorAvatar(user.getAvatar());
        postResponse.setAuthorName(user.getNickname());
        postResponse.setCommentCount(post.getCommentCount());
        postResponse.setComments(List.of());
        postResponse.setContent(post.getContent());
        postResponse.setCreatedAt(post.getCreatedAt());
        postResponse.setId(post.getId());
        postResponse.setImages(post.getImages());
        postResponse.setLikeCount(likeCount);
        postResponse.setLikedByMe(likedByMe);
        postResponse.setUserId(user.getId());
        return postResponse;
    }

    /**
     * 将评论实体转换为响应体，并查询补充作者、被回复者及当前用户点赞信息。
     *
     * @param comment 评论或回复实体
     * @return 评论展示响应
     */
    private CommentResponse toCommentResponse(PostComment comment) {
        User author = userMapper.selectById(comment.getUserId());
        CommentResponse resp = new CommentResponse();
        resp.setId(comment.getId());
        resp.setPostId(comment.getPostId());
        resp.setUserId(comment.getUserId());
        resp.setParentId(comment.getParentId());
        // 被回复者昵称（仅回复非空，顶层评论为 null）
        if (comment.getReplyToUserId() != null) {
            User replyToUser = userMapper.selectById(comment.getReplyToUserId());
            resp.setReplyToName(replyToUser.getNickname());
        }
        resp.setAuthorName(author.getNickname());
        resp.setAuthorAvatar(author.getAvatar());
        resp.setContent(comment.getContent());
        resp.setImages(comment.getImages());
        resp.setLikeCount(countCommentLikes(comment.getId()));
        resp.setLikedByMe(isCommentLiked(comment.getId()));
        resp.setCreatedAt(comment.getCreatedAt());
        return resp;
    }

    /**
     * 实时统计帖子点赞关系数。
     *
     * @param postId 帖子 ID
     * @return 点赞总数
     */
    private int countPostLikes(Long postId) {
        return Math.toIntExact(postLikeMapper.selectCount(
                new LambdaQueryWrapper<PostLike>()
                        .eq(PostLike::getPostId, postId)));
    }

    /**
     * 实时统计评论点赞关系数。
     *
     * @param commentId 评论 ID
     * @return 评论点赞总数
     */
    private int countCommentLikes(Long commentId) {
        return Math.toIntExact(commentLikeMapper.selectCount(
                new LambdaQueryWrapper<CommentLike>()
                        .eq(CommentLike::getCommentId, commentId)));
    }

    /**
     * 判断当前登录用户是否已点赞指定评论。
     *
     * @param commentId 评论 ID
     * @return 存在当前用户点赞记录时返回 true
     */
    private boolean isCommentLiked(Long commentId) {
        Long userId = UserContext.getUserId();
        return commentLikeMapper.selectCount(
                new LambdaQueryWrapper<CommentLike>()
                        .eq(CommentLike::getCommentId, commentId)
                        .eq(CommentLike::getUserId, userId)) > 0;
    }

    // 业务方法

    /**
     * 以当前用户为作者插入新帖子，并返回初始响应。
     *
     * <p>C-13：发帖时按作者粉丝数与阈值判定分发模式并固化到帖子；PUSH 模式同事务登记
     * t_feed_outbox，由中继投递 RocketMQ 异步扇出到粉丝收件箱。</p>
     *
     * @param postRequest 帖子正文和图片 URL 列表
     * @return 新帖子详情，当前用户尚未点赞
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public PostResponse postApost(PostRequest postRequest) {
        Long userId = UserContext.getUserId();
        log.info("发帖：userId={}, content={}, imageCount={}",
                userId, postRequest.getContent(), postRequest.getImages() == null ? 0 : postRequest.getImages().size());
        User user = userMapper.selectById(userId);
        // 发帖时刻按粉丝量动态判定分发模式并固化，不随之后阈值或粉丝数变化而回溯
        int deliveryMode = decideDeliveryMode(userId);
        // 创建post实例；显式写入发布时间，保证响应与收件箱 score 一致
        Post post = new Post();
        post.setUserId(userId);
        post.setImages(postRequest.getImages());
        post.setContent(postRequest.getContent());
        post.setDeliveryMode(deliveryMode);
        post.setCreatedAt(LocalDateTime.now().withNano(0));

        // 插入数据库
        postMapper.insert(post);
        if (deliveryMode == FeedConstants.DELIVERY_MODE_PUSH) {
            // 与帖子同事务登记扇出任务，避免「帖子成功、消息未发」导致收件箱永久缺失
            FeedOutbox outbox = new FeedOutbox();
            outbox.setPostId(post.getId());
            outbox.setAuthorId(userId);
            outbox.setDeliveryMode(deliveryMode);
            outbox.setStatus(FeedConstants.OUTBOX_STATUS_PENDING);
            outbox.setCursorFollowerId(0L);
            outbox.setRetryCount(0);
            outboxMapper.insert(outbox);
        }
        log.info("发帖成功：postId={}, userId={}, deliveryMode={}", post.getId(), userId, deliveryMode);

        // 包装响应数据（刚发布的新帖初始点赞数为 0，自己尚未点赞）
        return toResponse(post, user, 0, false);
    }

    /**
     * 按作者发帖时刻的粉丝数与阈值判定分发模式（C-13）。
     *
     * <p>粉丝数不超过阈值 → PUSH 写扩散；超过阈值 → PULL 读扩散。判定结果由调用方固化到
     * t_post.delivery_mode，后续阈值调整或粉丝数变化只影响新帖，不回溯。</p>
     *
     * @param authorId 作者用户 ID
     * @return 分发模式：0=PUSH / 1=PULL
     */
    private int decideDeliveryMode(Long authorId) {
        long followerCount = followMapper.selectCount(new LambdaQueryWrapper<Follow>()
                .eq(Follow::getFolloweeId, authorId));
        return followerCount > feedProperties.getFanoutThreshold()
                ? FeedConstants.DELIVERY_MODE_PULL : FeedConstants.DELIVERY_MODE_PUSH;
    }

    /**
     * 分页查询帖子，并批量补齐当前用户的点赞状态。
     *
     * @param mine 是否只查询当前用户发布的帖子
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @return 按创建时间倒序的帖子分页结果
     */
    @Override
    public PageResult<PostResponse> postList(boolean mine, int pageNum, int pageSize) {
        Long userId = UserContext.getUserId();
        log.info("帖子列表查询：userId={}, mine={}, pageNum={}, pageSize={}", userId, mine, pageNum, pageSize);
        // 1. 分页查询：mine=true 才过滤当前用户，否则查全部
        Page<Post> page = postMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Post>()
                        .eq(mine, Post::getUserId, userId)
                        .orderByDesc(Post::getCreatedAt));
        // 2. 批量装配作者、实时点赞数与点赞状态，返回总数 + 当前页数据
        PageResult<PostResponse> result = toPostPage(page, userId);
        log.info("帖子列表查询完成：userId={}, total={}, pageCount={}",
                userId, page.getTotal(), result.getRecords().size());
        return result;
    }

    /**
     * 把当前页帖子批量装配为响应体：一次批量查作者，一次批量读取实时点赞数与当前用户点赞状态，避免 N+1。
     *
     * @param page 帖子分页结果
     * @param viewerId 当前登录用户 ID
     * @return 帖子分页响应
     */
    private PageResult<PostResponse> toPostPage(Page<Post> page, Long viewerId) {
        List<Post> pagePosts = page.getRecords();
        if (pagePosts.isEmpty()) {
            return new PageResult<>(page.getTotal(), List.of());
        }
        Set<Long> authorIds = pagePosts.stream().map(Post::getUserId).collect(Collectors.toSet());
        Map<Long, User> authorMap = userMapper.selectBatchIds(authorIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
        List<Long> postIds = pagePosts.stream().map(Post::getId).toList();
        // 点赞数与点赞状态优先读 Redis 缓存，缺失由 LikeCounterService 回源数据库
        Map<Long, Integer> likeCounts = likeCounterService.getLikeCounts(postIds);
        Set<Long> likedPostIds = likeCounterService.getLikedPostIds(viewerId, postIds);
        List<PostResponse> records = pagePosts.stream()
                .map(post -> toResponse(post, authorMap.get(post.getUserId()),
                        likeCounts.getOrDefault(post.getId(),
                                post.getLikeCount() == null ? 0 : post.getLikeCount()),
                        likedPostIds.contains(post.getId())))
                .toList();
        return new PageResult<>(page.getTotal(), records);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageResult<PostResponse> listPostsByUser(Long userId, int pageNum, int pageSize) {
        Long me = UserContext.getUserId();
        if (userMapper.selectById(userId) == null) {
            throw new BusinessException(404, "用户不存在");
        }
        Page<Post> page = postMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Post>()
                        .eq(Post::getUserId, userId)
                        .orderByDesc(Post::getCreatedAt)
                        .orderByDesc(Post::getId));
        return toPostPage(page, me);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public FeedPageResult<PostResponse> followingFeed(String cursor, int pageSize) {
        return feedService.followingFeed(cursor, pageSize);
    }

    /**
     * 按 ID 查询单条帖子详情，并回填当前用户点赞状态。
     *
     * <p>点赞数直接取帖子冗余计数，不再实时统计；作者信息单次主键查询补全。</p>
     *
     * @param id 帖子 ID
     * @return 帖子详情响应
     * @throws BusinessException 帖子不存在时返回 404
     */
    @Override
    public PostResponse getPostDetail(Long id) {
        Long userId = UserContext.getUserId();
        log.info("查询帖子详情：postId={}, userId={}", id, userId);
        // 1.校验帖子是否存在
        Post post = postMapper.selectById(id);
        if (post == null) {
            log.warn("查询帖子详情失败-帖子不存在：postId={}, userId={}", id, userId);
            throw new BusinessException(404, "抱歉，帖子不存在了~");
        }
        // 2.补作者信息 + 实时点赞数与当前用户点赞态（Redis 优先，缺失回源数据库）
        List<Long> postIds = List.of(id);
        int likeCount = likeCounterService.getLikeCounts(postIds)
                .getOrDefault(id, post.getLikeCount() == null ? 0 : post.getLikeCount());
        boolean likedByMe = likeCounterService.getLikedPostIds(userId, postIds).contains(id);
        return toResponse(post, userMapper.selectById(post.getUserId()), likeCount, likedByMe);
    }

    /**
     * 查询指定帖子的评论及回复，按评论 ID 升序返回。
     *
     * @param postId 帖子 ID
     * @return 带作者、被回复者和点赞信息的评论列表
     * @throws BusinessException 帖子不存在时返回 404
     */
    @Override
    public List<CommentResponse> commentList(Long postId) {
        // 校验帖子是否存在
        if (postMapper.selectById(postId) == null) {
            log.warn("查询评论失败-帖子不存在：postId={}", postId);
            throw new BusinessException(404, "抱歉，帖子不存在了~");
        }
        List<PostComment> comments = postCommentMapper.selectList(
                new LambdaQueryWrapper<PostComment>()
                        .eq(PostComment::getPostId, postId)
                        .orderByAsc(PostComment::getId));
        return comments.stream().map(this::toCommentResponse).toList();
    }

    /**
     * 在同一事务中删除本人帖子的评论点赞、评论、帖子点赞和帖子本体。
     *
     * @param id 帖子 ID
     * @throws IllegalArgumentException 帖子不存在或不属于当前用户时抛出
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deletePost(Long id) {
        Long userId = UserContext.getUserId();
        log.info("删除帖子：postId={}, userId={}", id, userId);
        // 检查帖子是否存在
        Post post = postMapper.selectById(id);
        if (post == null) {
            log.warn("删除帖子失败-帖子不存在：postId={}, userId={}", id, userId);
            throw new IllegalArgumentException("帖子不存在");
        }
        // 检查帖子是否属于当前用户
        if (!post.getUserId().equals(userId)) {
            log.warn("删除帖子失败-越权访问：postId={}, userId={}, ownerId={}", id, userId, post.getUserId());
            throw new IllegalArgumentException("只能删除自己的帖子！");
        }
        // 按 post_id 删除该帖子的评论与点赞（deleteById 是按主键删，这里必须按外键 post_id 删）
        // 1. 查出帖子所有评论id
        List<Long> allIds = postCommentMapper.selectList(
                new LambdaQueryWrapper<PostComment>()
                        .select(PostComment::getId)
                        .eq(PostComment::getPostId, id))
                .stream().map(PostComment::getId).toList();

        // 2.先删除帖子评论相关点赞
        if (!allIds.isEmpty()) {
            commentLikeMapper.delete(new LambdaQueryWrapper<CommentLike>().in(CommentLike::getCommentId, allIds));
        }
        // 3.删除该帖子的评论与点赞
        postCommentMapper.delete(new LambdaQueryWrapper<PostComment>()
                .eq(PostComment::getPostId, id));
        postLikeMapper.delete(new LambdaQueryWrapper<PostLike>()
                .eq(PostLike::getPostId, id));
        // 最后删帖子本体
        postMapper.deleteById(id);
        log.info("删除帖子成功：postId={}, userId={}", id, userId);
    }

    /**
     * 切换当前用户对评论的点赞状态，唯一索引用于兜底并发重复插入。
     *
     * @param commentId 评论 ID
     * @return 实时统计的评论点赞数及切换后的点赞状态
     * @throws BusinessException 评论不存在时返回 404
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public LikeResult toggleCommentLike(Long commentId) {
        Long userId = UserContext.getUserId();
        log.info("评论点赞切换：commentId={}, userId={}", commentId, userId);
        // 校验评论存在
        if (postCommentMapper.selectById(commentId) == null) {
            log.warn("评论点赞失败-评论不存在：commentId={}, userId={}", commentId, userId);
            throw new BusinessException(404, "评论不存在");
        }
        // 查当前点赞状态
        CommentLike existing = commentLikeMapper.selectOne(
                new LambdaQueryWrapper<CommentLike>()
                        .eq(CommentLike::getCommentId, commentId)
                        .eq(CommentLike::getUserId, userId));
        if (existing != null) {
            // 已赞 → 取消
            commentLikeMapper.deleteById(existing.getId());
            log.info("取消评论点赞：commentId={}, userId={}", commentId, userId);
            return new LikeResult(countCommentLikes(commentId), false);
        } else {
            // 未赞 → 点赞（UNIQUE(comment_id,user_id) 兜底防并发重复）
            CommentLike like = new CommentLike();
            like.setCommentId(commentId);
            like.setUserId(userId);
            try {
                commentLikeMapper.insert(like);
            } catch (DuplicateKeyException e) {
                log.warn("你已经赞过了");
            }
            log.info("评论点赞成功：commentId={}, userId={}", commentId, userId);
            return new LikeResult(countCommentLikes(commentId), true);
        }
    }

    /**
     * 回复顶层评论或楼中楼回复，并原子增加所属帖子的评论数。
     *
     * @param commentId 被回复的评论 ID
     * @param request 回复内容与图片，至少一项非空
     * @return 新回复的完整展示信息
     * @throws IllegalArgumentException 回复内容和图片均为空时抛出
     * @throws BusinessException 被回复评论不存在时返回 404
     */
    @Override
    public CommentResponse replyComment(Long commentId, CommentRequest request) {
        Long userId = UserContext.getUserId();
        log.info("回复评论：commentId={}, userId={}", commentId, userId);
        // 校验：文字与图片至少填一个
        boolean hasContent = request.getContent() != null && !request.getContent().isBlank();
        boolean hasImages = request.getImages() != null && !request.getImages().isEmpty();
        if (!hasContent && !hasImages) {
            log.warn("回复评论失败-内容为空：commentId={}, userId={}", commentId, userId);
            throw new IllegalArgumentException("请填写内容或上传图片，至少填一个");
        }
        // 校验被回复的评论存在
        PostComment parent = postCommentMapper.selectById(commentId);
        if (parent == null) {
            log.warn("回复评论失败-被回复评论不存在：commentId={}, userId={}", commentId, userId);
            throw new BusinessException(404, "评论不存在");
        }

        // 取顶层评论
        Long rootId = parent.getParentId() == null ? parent.getId() : parent.getParentId();
        // 新建回复：parent_id 指向顶层评论，post_id 沿用父评论所属帖子；
        // reply_to_user_id 记录实际被回复者（B站式：每条回复都显示"回复 xxx"）
        PostComment reply = new PostComment();
        reply.setPostId(parent.getPostId());
        reply.setUserId(userId);
        reply.setParentId(rootId);
        reply.setReplyToUserId(parent.getUserId());
        reply.setContent(request.getContent());
        reply.setImages(request.getImages());
        postCommentMapper.insert(reply);
        // 回增帖子评论计数（原子 SQL，避免并发覆盖）
        postMapper.update(null, new LambdaUpdateWrapper<Post>()
                .eq(Post::getId, parent.getPostId())
                .setSql("comment_count = comment_count + 1"));
        log.info("回复评论成功：replyId={}, commentId={}, userId={}", reply.getId(), commentId, userId);
        return toCommentResponse(reply);
    }

    /**
     * 切换当前用户对帖子的点赞状态（C-13）。
     *
     * <p>委托 LikeCounterService：Redis Lua 原子切换实时计数，点赞关系经顺序消息异步落库，
     * 计数经延迟消息回写；Redis 不可用时的旧同步链路保留为 {@link #togglePostLikeInDb(Long)}。</p>
     *
     * @param postId 帖子 ID
     * @return 实时点赞数及切换后的点赞状态
     * @throws BusinessException 帖子不存在时返回 404；缓存与消息降级均失败返回 503
     */
    @Override
    public LikeResult togglePostLike(Long postId) {
        return likeCounterService.toggleLike(postId);
    }

    /**
     * 既有同步点赞链路（C-13 保留作降级路径）：事务内写 t_post_like 并原子增减 t_post.like_count。
     *
     * <p>并发插入触发唯一键冲突时按已点赞幂等处理；取消点赞使用 GREATEST 防止计数为负。
     * 当前主链路已由 LikeCounterService 替代，本方法预留给 US4 故障降级接入。</p>
     *
     * @param postId 帖子 ID
     * @return 实时统计的帖子点赞数及切换后的点赞状态
     * @throws BusinessException 帖子不存在时返回 404
     */
    @Transactional(rollbackFor = Exception.class)
    private LikeResult togglePostLikeInDb(Long postId) {
        Long userId = UserContext.getUserId();// 当前用户id
        log.info("帖子点赞降级切换：postId={}, userId={}", postId, userId);
        Post post = postMapper.selectById(postId);// 将要操作的帖子
        // 1.校验帖子是否存在
        if (post == null) {
            log.warn("帖子点赞失败-帖子不存在：postId={}, userId={}", postId, userId);
            throw new BusinessException(404, "点赞帖子不存在或已被删除");
        }
        // 2.查看当前点赞状态
        PostLike isLike = postLikeMapper.selectOne(
                new LambdaQueryWrapper<PostLike>()
                        .eq(PostLike::getPostId, postId)
                        .eq(PostLike::getUserId, userId));
        if (isLike == null) {
            // 如果没有点赞，则点赞
            PostLike like = new PostLike();
            like.setPostId(postId);
            like.setUserId(userId);
            try {
                postLikeMapper.insert(like);
                // 同步帖子冗余计数（原子 +1，与 comment_count 同模式；UNIQUE 约束兜底防并发重复）
                postMapper.update(null, new LambdaUpdateWrapper<Post>()
                        .eq(Post::getId, postId)
                        .setSql("like_count = like_count + 1"));
                log.info("帖子点赞成功：postId={}, userId={}", postId, userId);
            } catch (DuplicateKeyException e) {
                log.warn("帖子点赞并发幂等：postId = {},userId = {}", postId, userId);
            }
            return new LikeResult(countPostLikes(postId), true);
        } else {
            // 点赞了，取消点赞
            postLikeMapper.deleteById(isLike.getId());
            // 原子 -1，GREATEST 兜底防止异常数据减成负数
            postMapper.update(null, new LambdaUpdateWrapper<Post>()
                    .eq(Post::getId, postId)
                    .setSql("like_count = GREATEST(like_count - 1, 0)"));
            log.info("取消帖子点赞：postId={}, userId={}", postId, userId);
            return new LikeResult(countPostLikes(postId), false);
        }

    }

    /**
     * 对存在的帖子发布顶层评论，并原子增加帖子评论计数。
     *
     * @param postId 帖子 ID
     * @param commentRequest 评论正文和图片 URL 列表
     * @return 新评论的完整展示信息
     * @throws BusinessException 帖子不存在时返回 404
     */
    @Override
    public CommentResponse commentApost(Long postId, CommentRequest commentRequest) {
        Long userId = UserContext.getUserId();
        log.info("评论帖子：postId={}, userId={}", postId, userId);
        // 校验帖子是否存在
        if (postMapper.selectById(postId) == null) {
            log.warn("评论帖子失败-帖子不存在：postId={}, userId={}", postId, userId);
            throw new BusinessException(404, "抱歉，帖子不存在了~");
        }
        PostComment postComment = new PostComment();
        postComment.setContent(commentRequest.getContent());
        postComment.setPostId(postId);
        postComment.setUserId(userId);
        postComment.setImages(commentRequest.getImages());
        postCommentMapper.insert(postComment);
        // 回增帖子评论计数（原子 SQL，避免并发覆盖）
        postMapper.update(null, new LambdaUpdateWrapper<Post>()
                .eq(Post::getId, postComment.getPostId())
                .setSql("comment_count = comment_count + 1"));
        log.info("评论帖子成功：commentId={}, postId={}, userId={}", postComment.getId(), postId, userId);
        return toCommentResponse(postComment);

    }

    /**
     * 在事务中删除本人评论及其直接回复和点赞，并按实际删除数量回减帖子评论数。
     *
     * @param commentId 待删除评论 ID
     * @throws BusinessException 评论不存在时返回 404；非本人评论也返回 404 以避免越权探测
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delComment(Long commentId) {
        PostComment postComment = postCommentMapper.selectById(commentId);
        if (postComment == null) {// 检查评论是否存在
            log.warn("删除评论失败-评论不存在：commentId={}", commentId);
            throw new BusinessException(404, "抱歉，评论不存在");
        }
        // 权限校验，检查是否为自己的评论（Long 用 equals 比较，避免引用比较误判）
        Long userId = UserContext.getUserId();
        if (!userId.equals(postComment.getUserId())) {
            log.warn("删除评论失败-越权访问：commentId={}, ownerId={}, userId={}", commentId, postComment.getUserId(), userId);
            throw new BusinessException(404, "只能删除自己的评论");
        }
        // 删除其关联回复数（本体 + 直接回复），用于回减帖子评论计数

        List<Long> childIds = postCommentMapper.selectList(
                new LambdaQueryWrapper<PostComment>()
                        .select(PostComment::getId)
                        .eq(PostComment::getParentId, commentId))
                .stream().map(PostComment::getId).toList();
        long deleteCount = 1 + childIds.size();
        List<Long> allIds = new ArrayList<>(childIds);
        allIds.add(commentId);
        if (!allIds.isEmpty()) {
            commentLikeMapper.delete(new LambdaQueryWrapper<CommentLike>().in(CommentLike::getCommentId, allIds));
            postCommentMapper.delete(new LambdaQueryWrapper<PostComment>().in(PostComment::getId, allIds));
        }
        // 回减帖子评论计数（原子 SQL，避免并发覆盖）
        postMapper.update(null, new LambdaUpdateWrapper<Post>()
                .eq(Post::getId, postComment.getPostId())
                .setSql("comment_count =GREATEST( comment_count - " + deleteCount + ",0)"));
        log.info("删除评论成功：commentId={}, postId={}, userId={}", commentId, postComment.getPostId(), userId);
    }

}
