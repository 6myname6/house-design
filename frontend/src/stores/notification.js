import { defineStore } from 'pinia'
import { getNotificationSummary } from '../api/message'

/**
 * 站内通知角标状态：关注通知未读、关注动态未读（小圈导航红点）、私信未读总数、
 * 系统通知未读与互动消息未读。
 * 由 TabBar 定时轮询与页面操作后主动 refresh，登出/切换账号时 reset。
 */
export const useNotificationStore = defineStore('notification', {
  state: () => ({
    // 关注通知未读数（谁关注了我且我还没看）：计入消息入口角标
    followUnread: 0,
    // 关注动态未读新帖数：>0 时左侧「小圈」导航显示红点
    feedUnread: 0,
    // 私信未读总数：计入消息入口角标
    messageUnread: 0,
    // 系统通知未读数（生成成功/失败）：计入消息入口角标
    systemUnread: 0,
    // 互动消息未读数（点赞/评论/回复）：计入消息入口角标
    interactionUnread: 0
  }),
  getters: {
    // 消息入口未读角标总数 = 系统通知 + 互动消息 + 关注通知 + 私信（feedUnread 仅用于小圈红点）
    totalUnread: (state) =>
      state.messageUnread +
      state.followUnread +
      state.systemUnread +
      state.interactionUnread
  },
  actions: {
    // 拉取未读汇总；失败静默，保留上次数值等待下次轮询，不阻塞页面
    async refresh() {
      try {
        const res = await getNotificationSummary()
        this.followUnread = Number(res?.followUnread) || 0
        this.feedUnread = Number(res?.feedUnread) || 0
        this.messageUnread = Number(res?.messageUnread) || 0
        this.systemUnread = Number(res?.systemUnread) || 0
        this.interactionUnread = Number(res?.interactionUnread) || 0
      } catch {
        // 静默失败：角标是辅助信息，不影响主流程
      }
    },
    // 清理本地角标（登出 / 切换账号时调用）
    reset() {
      this.followUnread = 0
      this.feedUnread = 0
      this.messageUnread = 0
      this.systemUnread = 0
      this.interactionUnread = 0
    }
  }
})
