package com.housedesign.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 站内通知实体，对应表 t_notification。
 *
 * <p>承载「系统通知」（生成成功/失败）与「互动消息」（帖子被赞/被评论/评论被回复）；
 * 按 category 区分大类，is_read 标记接收者是否已读，进入对应子列表时批量置已读。</p>
 */
@Data
@TableName("t_notification")
public class Notification {

    /** 通知 ID（PK，自增） */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 接收者用户 ID（逻辑外键 → t_user.id） */
    private Long userId;

    /** 通知分类：1=系统通知 / 2=互动消息 */
    private Integer category;

    /** 通知类型：1=生成成功 / 2=生成失败 / 3=帖子被赞 / 4=帖子被评论 / 5=评论被回复 */
    private Integer type;

    /** 互动触发者用户 ID（逻辑外键 → t_user.id）；系统通知为 null */
    private Long actorId;

    /** 关联帖子 ID（互动消息点击跳转目标） */
    private Long postId;

    /** 关联评论/回复 ID：4=新评论 ID，5=新回复 ID，3=null */
    private Long commentId;

    /** 关联设计项目 ID（系统通知点击跳转目标） */
    private Long projectId;

    /** 关联生成任务 ID（逻辑外键 → t_generated_model.id） */
    private Long taskId;

    /** 通知标题快照 */
    private String title;

    /** 通知正文快照 */
    private String content;

    /** 是否已读：0=未读 / 1=已读 */
    private Integer isRead;

    /** 创建时间（列表排序依据） */
    @TableField("created_at")
    private LocalDateTime createdAt;
}
