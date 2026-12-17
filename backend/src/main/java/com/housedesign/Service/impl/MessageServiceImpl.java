package com.housedesign.Service.impl;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.housedesign.Service.FollowService;
import com.housedesign.Service.MessageService;
import com.housedesign.Utils.UserContext;
import com.housedesign.common.BusinessException;
import com.housedesign.dto.request.SendMessageRequest;
import com.housedesign.dto.response.ConversationDetailResponse;
import com.housedesign.dto.response.ConversationResponse;
import com.housedesign.dto.response.PageResult;
import com.housedesign.dto.response.PrivateMessageResponse;
import com.housedesign.entity.Conversation;
import com.housedesign.entity.PrivateMessage;
import com.housedesign.entity.User;
import com.housedesign.mapper.ConversationMapper;
import com.housedesign.mapper.PrivateMessageMapper;
import com.housedesign.mapper.UserMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 好友私信业务实现。
 *
 * <p>用户身份统一取自登录上下文；会话列表与详情按参与者维度查询，非参与者无会话；
 * 未读计数冗余在会话表 low_unread/high_unread，发送时原子 +1，打开会话时清零。</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MessageServiceImpl implements MessageService {

    /** 私信会话表 Mapper，维护最后消息摘要与双方未读计数。 */
    private final ConversationMapper conversationMapper;
    /** 私信消息表 Mapper。 */
    private final PrivateMessageMapper privateMessageMapper;
    /** 用户表 Mapper，用于校验对方存在与补全昵称头像。 */
    private final UserMapper userMapper;
    /** 关注服务，用于判定双方当前是否仍为好友。 */
    private final FollowService followService;

    /**
     * 校验目标用户存在，不存在时抛出 404 业务异常。
     *
     * @param userId 目标用户 ID
     * @return 用户实体
     */
    private User requireUser(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(404, "用户不存在");
        }
        return user;
    }

    /**
     * 按有序用户对查询会话记录。
     *
     * @param a 用户 A 的 ID
     * @param b 用户 B 的 ID
     * @return 会话记录；从未发送过消息时返回 null
     */
    private Conversation findConversation(Long a, Long b) {
        long low = Math.min(a, b);
        long high = Math.max(a, b);
        return conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getLowUserId, low)
                .eq(Conversation::getHighUserId, high));
    }

    /**
     * 从会话记录中解析对方用户 ID。
     *
     * @param conversation 会话记录
     * @param me 当前用户 ID
     * @return 对方用户 ID
     */
    private Long peerOf(Conversation conversation, Long me) {
        return me.equals(conversation.getLowUserId())
                ? conversation.getHighUserId()
                : conversation.getLowUserId();
    }

    /**
     * 将消息实体转换为响应体。
     *
     * @param message 消息实体
     * @return 私信消息响应
     */
    private PrivateMessageResponse toMessageResponse(PrivateMessage message) {
        PrivateMessageResponse resp = new PrivateMessageResponse();
        resp.setId(message.getId());
        resp.setConversationId(message.getConversationId());
        resp.setSenderId(message.getSenderId());
        resp.setReceiverId(message.getReceiverId());
        resp.setContent(message.getContent());
        resp.setCreatedAt(message.getCreatedAt());
        return resp;
    }

    /**
     * 将可空未读数归一为非负整数。
     *
     * @param value 数据库未读计数
     * @return 空值按 0 处理
     */
    private int nvl(Integer value) {
        return value == null ? 0 : value;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageResult<ConversationResponse> listConversations(int pageNum, int pageSize) {
        Long me = UserContext.getUserId();
        Page<Conversation> page = conversationMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Conversation>()
                        .and(w -> w.eq(Conversation::getLowUserId, me).or().eq(Conversation::getHighUserId, me))
                        .orderByDesc(Conversation::getLastMessageAt)
                        .orderByDesc(Conversation::getId));
        List<Conversation> conversations = page.getRecords();
        if (conversations.isEmpty()) {
            return new PageResult<>(page.getTotal(), List.of());
        }
        List<Long> peerIds = conversations.stream().map(c -> peerOf(c, me)).toList();
        Map<Long, User> userMap = userMapper.selectBatchIds(peerIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));
        Set<Long> friendIds = followService.findFriendIds(me, peerIds);
        List<ConversationResponse> records = new ArrayList<>();
        for (Conversation conversation : conversations) {
            Long peerId = peerOf(conversation, me);
            User peer = userMap.get(peerId);
            if (peer == null) {
                continue;
            }
            ConversationResponse resp = new ConversationResponse();
            resp.setConversationId(conversation.getId());
            resp.setPeerId(peerId);
            resp.setPeerNickname(peer.getNickname());
            resp.setPeerAvatar(peer.getAvatar());
            resp.setLastMessagePreview(conversation.getLastMessagePreview());
            resp.setLastMessageAt(conversation.getLastMessageAt());
            resp.setUnreadCount(me.equals(conversation.getLowUserId())
                    ? nvl(conversation.getLowUnread())
                    : nvl(conversation.getHighUnread()));
            resp.setCanSend(friendIds.contains(peerId));
            records.add(resp);
        }
        return new PageResult<>(page.getTotal(), records);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ConversationDetailResponse getConversation(Long peerId, int pageNum, int pageSize) {
        Long me = UserContext.getUserId();
        if (me.equals(peerId)) {
            throw new BusinessException(400, "不能和自己私信");
        }
        User peer = requireUser(peerId);
        ConversationDetailResponse detail = new ConversationDetailResponse();
        detail.setPeerId(peer.getId());
        detail.setPeerNickname(peer.getNickname());
        detail.setPeerAvatar(peer.getAvatar());
        detail.setFriend(followService.isFriend(me, peerId));
        Conversation conversation = findConversation(me, peerId);
        if (conversation == null) {
            detail.setConversationId(null);
            detail.setTotal(0L);
            detail.setMessages(List.of());
            return detail;
        }
        // 打开会话即清零当前用户的未读计数
        LambdaUpdateWrapper<Conversation> clearUnread = new LambdaUpdateWrapper<Conversation>()
                .eq(Conversation::getId, conversation.getId());
        if (me.equals(conversation.getLowUserId())) {
            clearUnread.set(Conversation::getLowUnread, 0);
        } else {
            clearUnread.set(Conversation::getHighUnread, 0);
        }
        conversationMapper.update(null, clearUnread);
        long total = privateMessageMapper.selectCount(new LambdaQueryWrapper<PrivateMessage>()
                .eq(PrivateMessage::getConversationId, conversation.getId()));
        // pageNum=1 为最新一页：按消息 ID 倒序取一页，再翻转为时间正序返回
        Page<PrivateMessage> page = privateMessageMapper.selectPage(new Page<>(pageNum, pageSize, false),
                new LambdaQueryWrapper<PrivateMessage>()
                        .eq(PrivateMessage::getConversationId, conversation.getId())
                        .orderByDesc(PrivateMessage::getId));
        List<PrivateMessage> messages = new ArrayList<>(page.getRecords());
        Collections.reverse(messages);
        detail.setConversationId(conversation.getId());
        detail.setTotal(total);
        detail.setMessages(messages.stream().map(this::toMessageResponse).toList());
        return detail;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public PrivateMessageResponse sendMessage(Long peerId, SendMessageRequest request) {
        Long me = UserContext.getUserId();
        if (me.equals(peerId)) {
            throw new BusinessException(400, "不能和自己私信");
        }
        requireUser(peerId);
        if (!followService.isFriend(me, peerId)) {
            throw new BusinessException(400, "仅好友之间可以私信");
        }
        String content = request.getContent().trim();
        if (content.isEmpty()) {
            throw new BusinessException(400, "消息内容不能为空");
        }
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Conversation conversation = findConversation(me, peerId);
        if (conversation == null) {
            Conversation created = new Conversation();
            created.setLowUserId(Math.min(me, peerId));
            created.setHighUserId(Math.max(me, peerId));
            created.setLowUnread(0);
            created.setHighUnread(0);
            created.setCreatedAt(now);
            created.setUpdatedAt(now);
            try {
                conversationMapper.insert(created);
                conversation = created;
            } catch (DuplicateKeyException e) {
                // 并发首次发送：唯一索引 uk_pair 兜底；用当前读（FOR UPDATE）绕过可重复读快照，取到对方已提交的会话
                conversation = conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getLowUserId, Math.min(me, peerId))
                        .eq(Conversation::getHighUserId, Math.max(me, peerId))
                        .last("FOR UPDATE"));
                if (conversation == null) {
                    throw e;
                }
            }
        }
        PrivateMessage message = new PrivateMessage();
        message.setConversationId(conversation.getId());
        message.setSenderId(me);
        message.setReceiverId(peerId);
        message.setContent(content);
        message.setCreatedAt(now);
        privateMessageMapper.insert(message);
        // 原子更新会话最后消息摘要，并只给接收方未读 +1
        String preview = content.length() > 200 ? content.substring(0, 200) : content;
        boolean receiverIsLow = peerId.equals(conversation.getLowUserId());
        conversationMapper.update(null, new LambdaUpdateWrapper<Conversation>()
                .eq(Conversation::getId, conversation.getId())
                .set(Conversation::getLastMessageId, message.getId())
                .set(Conversation::getLastMessagePreview, preview)
                .set(Conversation::getLastMessageAt, now)
                .setSql(receiverIsLow ? "low_unread = low_unread + 1" : "high_unread = high_unread + 1"));
        log.info("发送私信成功：messageId={}, conversationId={}, senderId={}, receiverId={}",
                message.getId(), conversation.getId(), me, peerId);
        return toMessageResponse(message);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int countUnreadTotal() {
        Long me = UserContext.getUserId();
        List<Conversation> conversations = conversationMapper.selectList(new LambdaQueryWrapper<Conversation>()
                .select(Conversation::getLowUserId, Conversation::getHighUserId,
                        Conversation::getLowUnread, Conversation::getHighUnread)
                .and(w -> w.eq(Conversation::getLowUserId, me).or().eq(Conversation::getHighUserId, me)));
        int total = 0;
        for (Conversation conversation : conversations) {
            total += me.equals(conversation.getLowUserId())
                    ? nvl(conversation.getLowUnread())
                    : nvl(conversation.getHighUnread());
        }
        return total;
    }
}
