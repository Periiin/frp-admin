<template>
  <div class="page-stack">
    <PageHeader title="客户端" subtitle="一台机器对应一份 frpc 配置" />

    <section class="m3-card">
      <EmptyState
        :icon="Monitor"
        title="客户端管理将在 M2 上线"
        description="客户端用于聚合 frpc 配置。后续还会接入 Agent，实现配置自动下发和热重载。"
      >
        <el-button type="primary" disabled>新建客户端（即将上线）</el-button>
      </EmptyState>

      <div class="hint-card">
        <div class="m3-label text-dim">设计说明</div>
        <p class="m3-body text-muted">
          隧道属于客户端，一个客户端生成一份 frpc.toml。手动模式下由用户复制安装命令，
          Agent 上线后由客户端自动拉取配置并 reload。
        </p>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { Monitor } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
</script>

<style scoped>
.hint-card {
  max-width: 640px;
  margin: 0 auto;
  padding: 20px;
  border-radius: var(--m3-radius-lg);
  background: var(--m3-surface-container);
}

.hint-card p {
  margin: 8px 0 0;
}
</style>
