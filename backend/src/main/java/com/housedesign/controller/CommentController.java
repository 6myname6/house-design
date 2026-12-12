package com.housedesign.controller;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.housedesign.Service.PostService;
import com.housedesign.Utils.Result;
import com.housedesign.common.BusinessException;
import com.housedesign.dto.request.CommentRequest;
import com.housedesign.dto.response.CommentResponse;
import com.housedesign.dto.response.LikeResult;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * 评论互动接口：支持评论点赞切换、回复评论及删除评论。
 */
@RequestMapping("/api/comments")
@RequiredArgsConstructor
@RestController
@Slf4j
public class CommentController {

    /** 帖子与评论业务服务，负责评论互动、回复和删除。 */
    private final PostService postService;

    /**
     * 切换当前用户对指定评论的点赞状态：未点赞则点赞，已点赞则取消。
     *
     * @param commentId 评论 ID
     * @return 切换后的点赞状态与点赞数量
     */
    @PostMapping("/{id}/like")
    public Result<LikeResult> toggleLike(@PathVariable("id") Long commentId) {
        return Result.success(postService.toggleCommentLike(commentId));
    }

    /**
     * 回复指定评论，形成评论的回复；文字内容和图片至少提供一项。
     *
     * @param commentId 被回复的评论 ID
     * @param request 回复内容、图片等参数
     * @return 创建成功的回复评论
     */
    @PostMapping("/{id}/replies")
    public Result<CommentResponse> reply(@PathVariable("id") Long commentId,
            @RequestBody @Valid CommentRequest request) {
        if ((request.getContent() == null || request.getContent().isBlank())
                && (request.getImages() == null || request.getImages().isEmpty())) {
            throw new BusinessException(400, "请填写内容或上传图片，至少填一个");
        }
        return Result.success(postService.replyComment(commentId, request));
    }

    /**
     * 删除指定评论，业务层校验当前用户的删除权限。
     *
     * @param commentId 待删除评论 ID
     * @return 删除成功的提示信息
     */
    @DeleteMapping("/{commentId}")
    public Result<String> delComment(@PathVariable(value = "commentId") Long commentId) {
        log.info("删除评论：{}", commentId);
        postService.delComment(commentId);
        return Result.success("删除成功！");

    }

}
