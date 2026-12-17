package com.housedesign.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 关注关系实体，对应表 t_follow。
 *
 * <p>一条记录表示单向关注；A→B 与 B→A 同时存在即互为好友。
 * is_read 同时承载被关注者的关注通知未读标记：0 未读 / 1 已读。</p>
 */
@Data
@TableName("t_follow")
public class Follow {

    /** 主键（PK，自增） */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 关注者用户 ID（逻辑外键 → t_user.id） */
    private Long followerId;

    /** 被关注者用户 ID（逻辑外键 → t_user.id） */
    private Long followeeId;

    /** 被关注者是否已读该条关注通知：0 未读 / 1 已读 */
    @TableField("is_read")
    private Integer isRead;

    /** 关注时间（用于过滤关注前旧帖与关注通知时间） */
    @TableField("created_at")
    private LocalDateTime createdAt;
}
