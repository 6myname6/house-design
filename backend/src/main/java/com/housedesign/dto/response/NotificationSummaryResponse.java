package com.housedesign.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 未读汇总响应体：供导航红点与消息入口未读角标轮询。
 *
 * <p>消息入口未读角标总数 = systemUnread + interactionUnread + followUnread + messageUnread；
 * feedUnread 仅用于小圈导航红点，不计入消息角标。</p>
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class NotificationSummaryResponse {

    /** 当前用户尚未查看的关注通知数（关注了当前用户且未读的记录数） */
    private Integer followUnread;

    /** 关注对象在关注之后发布且晚于已读时间、当前仍存在的帖子数 */
    private Integer feedUnread;

    /** 所有会话中当前用户的未读私信总数 */
    private Integer messageUnread;

    /** 当前用户未读系统通知数（t_notification：category=1 AND is_read=0） */
    private Integer systemUnread;

    /** 当前用户未读互动消息数（t_notification：category=2 AND is_read=0） */
    private Integer interactionUnread;
}
