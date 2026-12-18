package com.housedesign.controller;

import java.util.List;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.housedesign.Service.PostService;
import com.housedesign.Utils.Result;
import com.housedesign.common.BusinessException;
import com.housedesign.dto.request.CommentRequest;
import com.housedesign.dto.request.PostRequest;
import com.housedesign.dto.response.CommentResponse;
import com.housedesign.dto.response.FeedPageResult;
import com.housedesign.dto.response.LikeResult;
import com.housedesign.dto.response.PageResult;
import com.housedesign.dto.response.PostResponse;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 装修小圈接口：支持帖子发布、分页查询、删除、点赞以及帖子评论和评论列表查询。
 */
@RequestMapping("/api/posts")
@RequiredArgsConstructor
@RestController
@Slf4j
public class PostController {

    /** 帖子与评论业务服务，负责内容校验后的社区互动处理。 */
    private final PostService postService;

    /**
     * 发布装修小圈帖子；文字内容和图片至少提供一项。
     *
     * @param postRequest 帖子正文、图片等发布参数
     * @return 创建成功的帖子详情
     */
    @PostMapping()
    public Result<PostResponse> postApost(@RequestBody @Valid PostRequest postRequest) {
        // 防止内容图片都空
        boolean hasContent = postRequest.getContent() != null && !postRequest.getContent().isBlank();
        boolean hasImages = postRequest.getImages() != null && !postRequest.getImages().isEmpty();
        if (!hasContent && !hasImages) {
            throw new BusinessException(400, "请确认您要发表的内容！");
        }
        log.info("开始发表帖子：{}", postRequest);
        return Result.success(postService.postApost(postRequest));
    }

    /**
     * 分页查询社区帖子，可选择只查看当前用户发布的内容；分页参数会被限制在有效范围。
     *
     * @param mine 是否只查询当前用户的帖子，默认 false
     * @param pageNum 页码，小于 1 时修正为 1
     * @param pageSize 每页条数，小于 1 时修正为 20，大于 50 时修正为 50
     * @return 分页帖子列表
     */
    @GetMapping()
    public Result<PageResult<PostResponse>> postList(@RequestParam(value = "mine", defaultValue = "false") boolean mine,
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
        log.info("显示帖子");
        return Result.success(postService.postList(mine, pageNum, pageSize));
    }

    /**
     * 查询当前用户关注信息流（C-13 游标分页）。
     *
     * <p>不传 cursor 表示首次加载（推进已读水位并清零小圈红点）；传 cursor 表示翻页，不修改水位；
     * 推/拉两路来源由服务层合并去重，非法游标返回 400。</p>
     *
     * @param cursor 游标，格式 "&lt;score&gt;:&lt;postId&gt;"，非必须
     * @param pageSize 每页条数，小于 1 时修正为 20，大于 50 时修正为 50
     * @return 关注信息流游标分页结果（records / nextCursor / hasMore）
     */
    @GetMapping("/following")
    public Result<FeedPageResult<PostResponse>> followingFeed(
            @RequestParam(value = "cursor", required = false) String cursor,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        if (pageSize < 1) {
            pageSize = 20;
        }
        if (pageSize > 50) {
            pageSize = 50;
        }
        return Result.success(postService.followingFeed(cursor, pageSize));
    }

    /**
     * 查询单条帖子详情；评论列表由独立接口获取。
     *
     * @param id 帖子 ID
     * @return 帖子详情，含作者信息与当前用户点赞状态
     */
    @GetMapping("/{id}")
    public Result<PostResponse> getPostDetail(@PathVariable Long id) {
        return Result.success(postService.getPostDetail(id));
    }

    /**
     * 查询指定帖子的评论列表，并包含各评论下的回复。
     *
     * @param postId 帖子 ID
     * @return 帖子评论及回复列表
     */
    @GetMapping("/{postId}/comments")
    public Result<List<CommentResponse>> commentList(@PathVariable(value = "postId") Long postId) {
        return Result.success(postService.commentList(postId));
    }

    /**
     * 删除指定帖子，业务层校验帖子是否属于当前用户。
     *
     * @param id 待删除帖子 ID
     * @return 删除成功的提示信息
     */
    @DeleteMapping("/{id}")
    public Result<String> deletePost(@PathVariable Long id) {
        log.info("删除帖子：{}", id);
        postService.deletePost(id);
        return Result.success("删除成功");
    }

    /**
     * 切换当前用户对指定帖子的点赞状态。
     *
     * @param postId 帖子 ID
     * @return 切换后的点赞状态与点赞数量
     */
    @PostMapping("/{postId}/like")
    public Result<LikeResult> likeApost(@PathVariable(value = "postId") Long postId) {
        return Result.success(postService.togglePostLike(postId));
    }

    /**
     * 对指定帖子发表评论；评论内容和图片至少提供一项。
     *
     * @param postId 被评论的帖子 ID
     * @param commentRequest 评论正文、图片等参数
     * @return 创建成功的评论
     */
    @PostMapping("/{postId}/comments")
    public Result<CommentResponse> commentApost(@PathVariable(value = "postId") Long postId,
            @RequestBody @Valid CommentRequest commentRequest) {
        if ((commentRequest.getContent() == null || commentRequest.getContent().isBlank())
                && (commentRequest.getImages() == null || commentRequest.getImages().isEmpty())) {
            throw new BusinessException(400, "请发表您的评论内容！");
        }
        return Result.success(postService.commentApost(postId, commentRequest));
    }

}
