package com.housedesign.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 关注动态已读记录实体，对应表 t_follow_feed_read。
 *
 * <p>每个用户至多一行，记录上次进入「关注」信息流的时间，用于计算小圈红点未读数。</p>
 */
@Data
@TableName("t_follow_feed_read")
public class FollowFeedRead {

    /** 用户 ID（PK，逻辑外键 → t_user.id），由业务显式写入 */
    @TableId(type = IdType.INPUT)
    private Long userId;

    /** 上次进入关注信息流的时间 */
    @TableField("last_read_at")
    private LocalDateTime lastReadAt;

    /** 上次进入关注流时库中最大帖子 ID（同秒内新帖去重，避免漏计红点） */
    @TableField("last_read_post_id")
    private Long lastReadPostId;
}
