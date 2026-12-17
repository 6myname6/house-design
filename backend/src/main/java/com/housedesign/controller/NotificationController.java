package com.housedesign.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.housedesign.Service.FollowService;
import com.housedesign.Service.MessageService;
import com.housedesign.Utils.Result;
import com.housedesign.dto.response.FollowNotificationResponse;
import com.housedesign.dto.response.NotificationSummaryResponse;
import com.housedesign.dto.response.PageResult;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 站内通知接口：未读汇总（导航红点/角标）与关注通知列表。
 */
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
@RestController
@Slf4j
public class NotificationController {

    /** 关注服务，提供关注通知未读、关注动态未读与关注通知列表。 */
    private final FollowService followService;

    /** 私信服务，提供私信未读总数。 */
    private final MessageService messageService;

    /**
     * 查询当前用户的未读汇总：关注通知未读、关注动态未读新帖数与私信未读总数。
     *
     * @return 未读汇总
     */
    @GetMapping("/summary")
    public Result<NotificationSummaryResponse> getSummary() {
        return Result.success(new NotificationSummaryResponse(
                followService.countFollowUnread(),
                followService.countFeedUnread(),
                messageService.countUnreadTotal()));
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
        if (pageSize > 50) {
            pageSize = 50;
        }
        return Result.success(followService.listFollowNotifications(pageNum, pageSize));
    }
}
