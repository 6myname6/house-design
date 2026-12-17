package com.housedesign.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 私信消息实体，对应表 t_private_message。
 *
 * <p>仅好友之间可发送，内容为纯文本，去除首尾空白后 1–500 字；消息不可编辑或撤回。</p>
 */
@Data
@TableName("t_private_message")
public class PrivateMessage {

    /** 消息 ID（PK，自增） */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属会话 ID（逻辑外键 → t_conversation.id） */
    private Long conversationId;

    /** 发送者用户 ID */
    private Long senderId;

    /** 接收者用户 ID */
    private Long receiverId;

    /** 纯文本消息内容（1–500 字） */
    private String content;

    /** 发送时间 */
    @TableField("created_at")
    private LocalDateTime createdAt;
}
