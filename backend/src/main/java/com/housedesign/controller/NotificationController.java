package com.housedesign.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.housedesign.Service.FollowService;
import com.housedesign.Service.MessageService;
import com.housedesign.Service.NotificationService;
import com.housedesign.Utils.Result;
import com.housedesign.dto.response.FollowNotificationResponse;
import com.housedesign.dto.response.InteractionNotificationResponse;
import com.housedesign.dto.response.NotificationSummaryResponse;
import com.housedesign.dto.response.PageResult;
import com.housedesign.dto.response.SystemNotificationResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 站内通知接口：未读汇总（导航红点/角标）、系统通知列表、互动消息列表与关注通知列表。
 */
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
@RestController
@Slf4j
public class NotificationController {

    /** 消息入口单页最大条数（pageSize 上限）。 */
    private static final int MAX_PAGE_SIZE = 50;

    /** 关注服务，提供关注通知未读、关注动态未读与关注通知列表。 */
    private final FollowService followService;

    /** 私信服务，提供私信未读总数。 */
    private final MessageService messageService;

    /** 站内通知服务，提供系统通知/互动消息列表与未读数。 */
    private final NotificationService notificationService;

    /**
     * 查询当前用户的未读汇总：关注通知未读、关注动态未读新帖数、私信未读总数、系统通知未读与互动消息未读。
     *
     * @return 未读汇总
     */
    @GetMapping("/summary")
    public Result<NotificationSummaryResponse> getSummary() {
        return Result.success(new NotificationSummaryResponse(
                followService.countFollowUnread(),
                followService.countFeedUnread(),
                messageService.countUnreadTotal(),
                notificationService.countUnread(NotificationService.CATEGORY_SYSTEM),
                notificationService.countUnread(NotificationService.CATEGORY_INTERACTION)));
    }

    /**
     * 分页查询当前用户的系统通知（生成成功/失败）；请求即把系统通知未读批量置已读。
     *
     * @param pageNum 页码，小于 1 时修正为 1
     * @param pageSize 每页条数，小于 1 时修正为 20，大于 50 时修正为 50
     * @return 系统通知分页列表
     */
    @GetMapping("/system")
    public Result<PageResult<SystemNotificationResponse>> listSystem(
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        if (pageNum < 1) {
            pageNum = 1;
        }
        if (pageSize < 1) {
            pageSize = 20;
        }
        if (pageSize > MAX_PAGE_SIZE) {
            pageSize = MAX_PAGE_SIZE;
        }
        return Result.success(notificationService.listSystem(pageNum, pageSize));
    }

    /**
     * 分页查询当前用户的互动消息（帖子被赞/被评论/评论被回复）；请求即把互动消息未读批量置已读。
     *
     * @param pageNum 页码，小于 1 时修正为 1
     * @param pageSize 每页条数，小于 1 时修正为 20，大于 50 时修正为 50
     * @return 互动消息分页列表
     */
    @GetMapping("/interactions")
    public Result<PageResult<InteractionNotificationResponse>> listInteractions(
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        if (pageNum < 1) {
            pageNum = 1;
        }
        if (pageSize < 1) {
            pageSize = 20;
        }
        if (pageSize > MAX_PAGE_SIZE) {
            pageSize = MAX_PAGE_SIZE;
        }
        return Result.success(notificationService.listInteractions(pageNum, pageSize));
    }

    /**
     * 分页查询关注了当前用户的关注通知列表；请求即把关注通知批量置为已读。
     *
     * @param pageNum 页码，小于 1 时修正为 1
     * @param pageSize 每页条数，小于 1 时修正为 20，大于 50 时修正为 50
     * @return 关注通知分页列表
     */
    @GetMapping("/follows")
    public Result<PageResult<FollowNotificationResponse>> listFollowNotifications(
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        if (pageNum < 1) {
            pageNum = 1;
        }
        if (pageSize < 1) {
            pageSize = 20;
        }
        if (pageSize > MAX_PAGE_SIZE) {
            pageSize = MAX_PAGE_SIZE;
        }
        return Result.success(followService.listFollowNotifications(pageNum, pageSize));
    }
}
