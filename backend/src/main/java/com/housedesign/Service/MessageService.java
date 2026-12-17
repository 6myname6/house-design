package com.housedesign.Service;

import com.housedesign.dto.request.SendMessageRequest;
import com.housedesign.dto.response.ConversationDetailResponse;
import com.housedesign.dto.response.ConversationResponse;
import com.housedesign.dto.response.PageResult;
import com.housedesign.dto.response.PrivateMessageResponse;

/**
 * 好友私信服务：会话列表、会话详情、发送消息与私信未读汇总。
 *
 * <p>会话按有序用户对 (lowUserId, highUserId) 唯一；仅好友（双向关注）可发送；
 * 打开会话时清零当前用户未读数；发送时同事务写入消息并原子更新会话摘要与对方未读。</p>
 */
public interface MessageService {

    /**
     * 分页查询当前用户的私信会话列表，按最后消息时间倒序。
     *
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @return 会话分页结果，含对方信息、未读数与是否仍可发送
     */
    PageResult<ConversationResponse> listConversations(int pageNum, int pageSize);

    /**
     * 打开与指定用户的会话：返回对方信息、好友状态与最新一页消息，并清零当前用户未读数。
     *
     * @param peerId 对方用户 ID
     * @param pageNum 页码，1 表示最新一页，2 表示更早一页
     * @param pageSize 每页条数
     * @return 会话详情，消息按发送时间正序（页内升序）
     */
    ConversationDetailResponse getConversation(Long peerId, int pageNum, int pageSize);

    /**
     * 向好友发送一条纯文本私信；首次发送时自动创建会话。
     *
     * @param peerId 接收者用户 ID
     * @param request 消息内容
     * @return 新消息响应
     */
    PrivateMessageResponse sendMessage(Long peerId, SendMessageRequest request);

    /**
     * 统计当前用户所有会话的未读私信总数，用于导航角标汇总。
     *
     * @return 未读私信总数
     */
    int countUnreadTotal();
}
