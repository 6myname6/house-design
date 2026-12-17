<template>
  <div class="page">
    <header class="page-header">
      <el-page-header @back="goBack">
        <template #content>
          <span class="title">私信</span>
        </template>
      </el-page-header>
    </header>
    <div class="state-box">
      <el-empty description="聊天功能建设中，敬请期待" :image-size="80" />
    </div>
  </div>
</template>

<script setup>
import { useRouter } from 'vue-router'

const router = useRouter()

/** 返回上一页，无历史时回消息列表 */
function goBack() {
  if (window.history.length > 1) router.back()
  else router.push('/messages')
}
</script>

<style scoped>
.page {
  max-width: var(--hd-container-max);
  margin: 0 auto;
  padding: var(--hd-space-2) var(--hd-space-2) var(--hd-space-4);
}
.title {
  font-size: var(--hd-text-h3);
  font-weight: var(--hd-font-weight-medium);
}
.state-box {
  padding: var(--hd-space-4) 0;
}
</style>
