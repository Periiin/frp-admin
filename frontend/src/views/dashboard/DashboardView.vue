<template>
  <div v-loading="loading" class="page-stack">
    <PageHeader title="仪表盘" subtitle="frps 节点与隧道的实时概览">
      <el-button :icon="Refresh" @click="load">刷新</el-button>
      <el-button v-if="auth.isAdmin" type="primary" @click="router.push('/admin/nodes')">
        管理节点
      </el-button>
    </PageHeader>

    <el-alert
      v-if="auth.isAdmin && (overview?.openAlerts ?? 0) > 0"
      type="warning"
      :closable="false"
      show-icon
    >
      <template #title>
        有 {{ overview?.openAlerts }} 条未处理告警
        <el-button text size="small" @click="router.push('/admin/alerts')">查看</el-button>
      </template>
    </el-alert>

    <div class="grid-stats">
      <StatCard :icon="User" label="用户总数" :value="overview?.users ?? 0" hint="平台账号" />
      <StatCard
        :icon="Connection"
        label="隧道总数"
        :value="overview?.tunnels ?? 0"
        :hint="`在线 ${overview?.onlineTunnels ?? 0}`"
        tone="tertiary"
      />
      <StatCard
        :icon="Monitor"
        label="节点在线"
        :value="`${overview?.onlineNodes ?? 0}/${overview?.nodes ?? 0}`"
        hint="frps 节点"
        tone="success"
      />
      <StatCard
        :icon="DataLine"
        label="今日流量"
        :value="todayTraffic"
        :hint="trafficHint"
        tone="warning"
      />
    </div>

    <div class="grid-2">
      <section class="m3-card chart-card">
        <div class="card-head">
          <div>
            <div class="m3-title">流量趋势</div>
            <div class="m3-label text-muted">最近 7 天</div>
          </div>
          <div class="legend m3-label text-dim">上行 / 下行</div>
        </div>
        <TrafficChart v-if="hasTraffic" :points="chartPoints" />
        <EmptyState
          v-else
          :icon="DataLine"
          title="还没有流量数据"
          description="隧道启用并产生流量后，这里会显示每天的上下行趋势。"
        />
      </section>

      <section class="m3-card">
        <div class="card-head">
          <div class="m3-title">节点状态</div>
          <el-button v-if="auth.isAdmin" text size="small" @click="router.push('/admin/nodes')">
            管理
          </el-button>
        </div>

        <div v-if="nodes.length" class="node-list">
          <button
            v-for="node in nodes"
            :key="node.id"
            class="node-row"
            :class="{ clickable: auth.isAdmin }"
            @click="goNode(node.id)"
          >
            <span class="node-name">{{ node.name }}</span>
            <span class="m3-label text-dim">{{ node.version ? `v${node.version}` : '—' }}</span>
            <StatusChip :status="node.status" />
          </button>
        </div>
        <EmptyState
          v-else
          :icon="Monitor"
          title="还没有 frps 节点"
          description="添加一个节点后，平台才能生成并下发 frps 配置。"
        >
          <el-button v-if="auth.isAdmin" type="primary" @click="router.push('/admin/nodes')">
            添加节点
          </el-button>
        </EmptyState>
      </section>
    </div>

    <section class="m3-card">
      <div class="card-head">
        <div class="m3-title">最近操作</div>
        <el-button v-if="auth.isAdmin" text size="small" @click="router.push('/admin/audit')">
          查看全部
        </el-button>
      </div>

      <div v-if="audits.length" class="audit-list">
        <div v-for="item in audits" :key="item.id" class="audit-row">
          <div class="audit-action">{{ actionLabel(item.action) }}</div>
          <div class="audit-meta m3-label text-muted">
            {{ item.username || '系统' }} · {{ targetLabel(item.targetType) }}
            <template v-if="item.targetId"> #{{ item.targetId }}</template>
            · {{ item.ip || '-' }}
          </div>
          <div class="audit-time m3-label text-dim">{{ relativeTime(item.createdAt) }}</div>
        </div>
      </div>
      <EmptyState
        v-else
        :icon="Document"
        title="暂无操作记录"
        description="登录、节点配置变更等操作会记录在这里。"
      />
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Connection, DataLine, Document, Monitor, Refresh, User } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import StatCard from '@/components/StatCard.vue'
import StatusChip from '@/components/StatusChip.vue'
import EmptyState from '@/components/EmptyState.vue'
import TrafficChart from '@/components/TrafficChart.vue'
import { dashboardApi } from '@/api/dashboard'
import { useAuthStore } from '@/stores/auth'
import type { DashboardOverview, TrafficPoint } from '@/types'
import { formatBytes, relativeTime } from '@/utils/format'
import { actionLabel, targetLabel } from '@/utils/labels'

const auth = useAuthStore()
const router = useRouter()

const loading = ref(true)
const overview = ref<DashboardOverview | null>(null)
const traffic = ref<TrafficPoint[]>([])

const nodes = computed(() => overview.value?.nodeList ?? [])
const audits = computed(() => overview.value?.recentAudits ?? [])
const hasTraffic = computed(() =>
  traffic.value.some((point) => point.inBytes > 0 || point.outBytes > 0)
)
const chartPoints = computed(() =>
  traffic.value.map((point) => ({
    label: point.day.slice(5),
    inBytes: point.inBytes,
    outBytes: point.outBytes
  }))
)
const todayTraffic = computed(() =>
  formatBytes((overview.value?.todayInBytes ?? 0) + (overview.value?.todayOutBytes ?? 0))
)
const trafficHint = computed(
  () => `↑ ${formatBytes(overview.value?.todayInBytes)} · ↓ ${formatBytes(overview.value?.todayOutBytes)}`
)

async function load() {
  loading.value = true
  try {
    const [overviewData, trafficData] = await Promise.all([
      dashboardApi.overview(),
      dashboardApi.traffic(7)
    ])
    overview.value = overviewData
    traffic.value = trafficData
  } finally {
    loading.value = false
  }
}

function goNode(id: number) {
  if (auth.isAdmin) {
    router.push(`/admin/nodes/${id}`)
  }
}

onMounted(load)
</script>

<style scoped>
.card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.legend {
  padding-top: 4px;
}

.chart-card {
  min-height: 360px;
}

.node-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.node-row {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  padding: 14px 12px;
  border: none;
  border-radius: 14px;
  background: transparent;
  color: var(--m3-on-surface);
  font-family: inherit;
  font-size: 14px;
  text-align: left;
}

.node-row.clickable {
  cursor: pointer;
}

.node-row:hover {
  background: var(--m3-surface-container);
}

.node-name {
  flex: 1;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.audit-list {
  display: flex;
  flex-direction: column;
}

.audit-row {
  display: grid;
  grid-template-columns: minmax(120px, 1fr) minmax(0, 2fr) auto;
  gap: 16px;
  align-items: center;
  padding: 14px 4px;
  border-bottom: 1px solid var(--m3-surface-container-high);
}

.audit-row:last-child {
  border-bottom: none;
}

.audit-action {
  font-weight: 600;
}

.audit-meta {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.audit-time {
  white-space: nowrap;
}

@media (max-width: 720px) {
  .audit-row {
    grid-template-columns: 1fr auto;
  }

  .audit-meta {
    grid-column: 1 / -1;
    order: 3;
  }
}
</style>
