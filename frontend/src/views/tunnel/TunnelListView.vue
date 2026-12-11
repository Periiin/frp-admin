<template>
  <div class="page-stack">
    <PageHeader title="隧道" subtitle="TCP / HTTP 隧道与入口管理" />

    <section class="m3-card">
      <EmptyState
        :icon="Connection"
        title="隧道管理将在 M2 上线"
        description="下一步会支持创建 TCP / HTTP 隧道、端口与子域名自动分配、frpc 配置生成和一键安装。"
      >
        <el-button type="primary" disabled>新建隧道（即将上线）</el-button>
      </EmptyState>

      <div class="roadmap">
        <div class="roadmap-item">
          <span class="roadmap-index">01</span>
          <div>
            <div class="m3-title">创建隧道</div>
            <div class="m3-label text-muted">选择类型、填写本地服务、自动分配端口或子域名</div>
          </div>
        </div>
        <div class="roadmap-item">
          <span class="roadmap-index">02</span>
          <div>
            <div class="m3-title">生成配置</div>
            <div class="m3-label text-muted">按客户端聚合 frpc.toml，支持复制、下载与一键安装</div>
          </div>
        </div>
        <div class="roadmap-item">
          <span class="roadmap-index">03</span>
          <div>
            <div class="m3-title">观察状态</div>
            <div class="m3-label text-muted">在线状态、连接数与流量趋势，异常时给出提示</div>
          </div>
        </div>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { Connection } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
</script>

<style scoped>
.roadmap {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
  margin-top: 8px;
  padding-top: 24px;
  border-top: 1px solid var(--m3-surface-container-high);
}

.roadmap-item {
  display: flex;
  gap: 14px;
  align-items: flex-start;
}

.roadmap-index {
  width: 38px;
  height: 38px;
  border-radius: 12px;
  background: var(--m3-surface-container);
  color: var(--m3-on-surface-variant);
  display: grid;
  place-items: center;
  font-weight: 700;
  font-size: 13px;
  flex: none;
}

@media (max-width: 900px) {
  .roadmap {
    grid-template-columns: 1fr;
  }
}
</style>
