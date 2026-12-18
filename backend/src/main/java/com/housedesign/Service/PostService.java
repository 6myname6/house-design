package com.housedesign.Service;

import java.util.List;

import com.housedesign.dto.request.CommentRequest;
import com.housedesign.dto.request.PostRequest;
import com.housedesign.dto.response.CommentResponse;
import com.housedesign.dto.response.FeedPageResult;
import com.housedesign.dto.response.LikeResult;
import com.housedesign.dto.response.PageResult;
import com.housedesign.dto.response.PostResponse;

/**
 * 社区帖子、评论与点赞服务。
 *
 * <p>资源操作以当前登录用户为归属依据，支持帖子和评论的分页、发布、删除及点赞状态切换，
 * 并同步维护帖子冗余的点赞数和评论数。</p>
 */
public interface PostService {
    /**
     * 发布属于当前用户的新帖子。
     *
     * @param postRequest 帖子正文和图片 URL 列表
     * @return 含作者信息、初始计数和点赞状态的新帖子
     */
    PostResponse postApost(PostRequest postRequest);

    /**
     * 分页查询帖子列表。
     *
     * @param mine true 时仅查询当前用户发布的帖子，false 时查询全部可见帖子
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @return 按创建时间倒序排列的帖子分页结果，并附带当前用户点赞状态
     */
    PageResult<PostResponse> postList(boolean mine, int pageNum, int pageSize);

    /**
     * 分页查询指定用户发布的帖子，按发布时间倒序。
     *
     * @param userId 目标用户 ID，用户不存在时返回 404
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @return 该用户帖子的分页结果，含当前用户点赞状态
     */
    PageResult<PostResponse> listPostsByUser(Long userId, int pageNum, int pageSize);

    /**
     * 查询当前用户关注信息流（C-13 游标分页）。
     *
     * <p>首次加载（cursor 为空）推进关注流已读水位并清零小圈红点；携带游标翻页不修改水位；
     * 推/拉两路来源由 FeedService 合并去重。</p>
     *
     * @param cursor 游标，格式 "&lt;score&gt;:&lt;postId&gt;"，为空表示首次加载
     * @param pageSize 每页条数（控制器已夹紧 1–50）
     * @return 关注信息流游标分页结果
     */
    FeedPageResult<PostResponse> followingFeed(String cursor, int pageSize);

    /**
     * 查询单条帖子详情，供帖子详情页使用。
     *
     * <p>帖子对全体登录用户可见，不做作者归属限制；仅按 ID 取数并回填当前用户点赞状态。</p>
     *
     * @param id 帖子 ID
     * @return 帖子详情，含作者信息与当前用户点赞状态
     * @throws com.housedesign.common.BusinessException 帖子不存在时返回 404，不区分「不存在」与「无权查看」
     */
    PostResponse getPostDetail(Long id);

    /**
     * 删除当前用户自己的帖子及其评论、点赞关联数据。
     *
     * @param id 帖子 ID
     */
    void deletePost(Long id);

    /**
     * 查询指定帖子的全部顶层评论和回复。
     *
     * @param postId 帖子 ID，帖子必须存在
     * @return 按评论 ID 升序排列的评论及回复列表，包含作者、被回复者和点赞信息
     */
    List<CommentResponse> commentList(Long postId);

    /**
     * 切换当前用户对一条评论的点赞状态。
     *
     * @param commentId 评论 ID
     * @return 操作后的评论点赞总数和当前是否已点赞
     */
    LikeResult toggleCommentLike(Long commentId);

    /**
     * 回复指定评论。
     *
     * <p>回复统一挂到顶层评论下，parentId 指向顶层评论，replyToUserId 记录实际被回复者；
     * 评论内容与图片至少填写一项，成功后原子增加帖子评论计数。</p>
     *
     * @param commentId 被回复的评论 ID，可以是顶层评论或回复
     * @param request 回复正文和图片 URL 列表
     * @return 新创建的回复详情
     */
    CommentResponse replyComment(Long commentId, CommentRequest request);

    /**
     * 切换当前用户对帖子的点赞状态，并同步帖子冗余点赞数。
     *
     * @param postId 帖子 ID
     * @return 操作后的帖子点赞总数和当前是否已点赞
     */
    LikeResult togglePostLike(Long postId);

    /**
     * 对指定帖子发表顶层评论，并原子增加帖子评论计数。
     *
     * @param postId 帖子 ID
     * @param commentRequest 评论正文和图片 URL 列表
     * @return 新创建的评论详情
     */
    CommentResponse commentApost(Long postId, CommentRequest commentRequest);

    /**
     * 删除当前用户自己的评论及其直接回复、评论点赞，并回减帖子评论计数。
     *
     * @param commentId 评论 ID
     */
    void delComment(Long commentId);

}
