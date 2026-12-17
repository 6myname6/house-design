package com.housedesign.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 私信会话实体，对应表 t_conversation。
 *
 * <p>一对好友的对话容器：lowUserId &lt; highUserId 保证同一对用户唯一；
 * 冗余存储最后一条消息摘要与双方未读计数，供会话列表与角标一次查询。</p>
 */
@Data
@TableName("t_conversation")
public class Conversation {

    /** 会话 ID（PK，自增） */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 参与者中较小的用户 ID（逻辑外键 → t_user.id） */
    private Long lowUserId;

    /** 参与者中较大的用户 ID（逻辑外键 → t_user.id） */
    private Long highUserId;

    /** 最后一条消息 ID */
    private Long lastMessageId;

    /** 最后一条消息摘要（内容截断至 200 字内） */
    private String lastMessagePreview;

    /** 最后一条消息时间（会话列表排序依据） */
    private LocalDateTime lastMessageAt;

    /** lowUserId 的未读消息数 */
    private Integer lowUnread;

    /** highUserId 的未读消息数 */
    private Integer highUnread;

    /** 创建时间 */
    @TableField("created_at")
    private LocalDateTime createdAt;

    /** 更新时间 */
    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
