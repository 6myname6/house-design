<template>
  <div class="page">
    <header class="page-header">
      <h2 class="title">消息</h2>
    </header>
    <div class="state-box">
      <el-empty description="消息功能建设中，敬请期待" :image-size="80" />
    </div>
  </div>
</template>

<script setup>
// 占位页：Phase 5（US3 好友私信）实现会话列表与好友列表
</script>

<style scoped>
.page {
  max-width: var(--hd-container-max);
  margin: 0 auto;
  padding: var(--hd-space-2) var(--hd-space-2) var(--hd-space-4);
}
.title {
  margin: 0;
  font-size: var(--hd-text-h1);
  line-height: var(--hd-text-h1-line);
  font-weight: var(--hd-font-weight-medium);
}
.state-box {
  padding: var(--hd-space-4) 0;
}
</style>
