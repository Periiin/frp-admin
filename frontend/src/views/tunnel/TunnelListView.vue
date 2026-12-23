<template>
  <div class="page-stack">
    <PageHeader title="隧道" subtitle="TCP / HTTP 隧道与公网入口">
      <el-button :icon="Refresh" @click="load">刷新</el-button>
      <el-button type="primary" :icon="Plus" @click="router.push('/tunnels/new')">新建隧道</el-button>
    </PageHeader>

    <section class="m3-card">
      <div class="toolbar table-toolbar">
        <el-select v-model="type" placeholder="全部类型" clearable style="width: 130px" @change="load">
          <el-option label="TCP" value="TCP" />
          <el-option label="HTTP" value="HTTP" />
        </el-select>
        <el-select v-model="status" placeholder="全部状态" clearable style="width: 130px" @change="load">
          <el-option label="已启用" value="ENABLED" />
          <el-option label="已禁用" value="DISABLED" />
        </el-select>
        <el-input
          v-model="keyword"
          placeholder="搜索隧道名称"
          clearable
          style="max-width: 240px"
          @keyup.enter="load"
          @clear="load"
        />
        <el-button @click="load">搜索</el-button>
        <div class="spacer"></div>
        <span class="m3-label text-dim">共 {{ tunnels.length }} 条</span>
      </div>

      <div v-if="isMobile" v-loading="loading" class="mobile-list">
        <div v-for="row in tunnels" :key="row.id" class="mobile-item">
          <div class="mobile-item-head">
            <div class="mobile-item-title">{{ row.name }}</div>
            <StatusChip :status="row.runtimeStatus" />
          </div>
          <div class="mobile-item-meta">
            <span>{{ row.clientName || '—' }} · {{ row.type }}</span>
            <span class="mono">{{ row.localIp }}:{{ row.localPort }}</span>
          </div>
          <div class="mobile-item-text mono mobile-item-address">
            {{ row.accessAddress || '—' }}
          </div>
          <div class="mobile-item-foot">
            <span
              class="m3-label"
              :class="row.autoDisabled === 1 ? 'quota-sub' : 'text-dim'"
            >
              {{ row.autoDisabled === 1 ? '配额停用' : (row.status === 'ENABLED' ? '已启用' : '已禁用') }}
            </span>
            <div class="mobile-item-actions">
              <el-button size="small" @click="router.push(`/tunnels/${row.id}`)">详情</el-button>
              <el-button
                size="small"
                :disabled="row.autoDisabled === 1"
                @click="toggle(row)"
              >
                {{ row.status === 'ENABLED' ? '禁用' : '启用' }}
              </el-button>
              <el-button size="small" type="danger" plain @click="remove(row)">删除</el-button>
            </div>
          </div>
        </div>
      </div>

      <el-table v-else v-loading="loading" :data="tunnels">
        <el-table-column label="隧道" min-width="220">
          <template #default="{ row }">
            <div class="tunnel-name">{{ row.name }}</div>
            <div class="m3-label text-dim">{{ row.clientName || '—' }} · {{ row.type }}</div>
          </template>
        </el-table-column>
        <el-table-column label="本地服务" width="180">
          <template #default="{ row }">
            <span class="mono nowrap">{{ row.localIp }}:{{ row.localPort }}</span>
          </template>
        </el-table-column>
        <el-table-column label="公网入口" min-width="220">
          <template #default="{ row }">
            <div class="mono m3-label access-address">{{ row.accessAddress || '—' }}</div>
            <div class="m3-label text-dim nowrap">
              {{ row.type === 'TCP' ? `远程端口 ${row.remotePort}` : `子域名 ${row.subdomain}` }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="160">
          <template #default="{ row }">
            <StatusChip :status="row.runtimeStatus" />
            <div
              class="m3-label status-sub"
              :class="row.autoDisabled === 1 ? 'quota-sub' : 'text-dim'"
            >
              {{ row.autoDisabled === 1 ? '配额停用' : (row.status === 'ENABLED' ? '已启用' : '已禁用') }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200">
          <template #default="{ row }">
            <div class="table-actions">
              <el-button text size="small" @click="router.push(`/tunnels/${row.id}`)">详情</el-button>
              <el-tooltip
                v-if="row.autoDisabled === 1"
                content="流量配额超限，调整配额或下月自动恢复"
                placement="top"
              >
                <span class="tooltip-wrap">
                  <el-button text size="small" disabled>启用</el-button>
                </span>
              </el-tooltip>
              <el-button v-else text size="small" @click="toggle(row)">
                {{ row.status === 'ENABLED' ? '禁用' : '启用' }}
              </el-button>
              <el-button text size="small" type="danger" @click="remove(row)">删除</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <EmptyState
        v-if="!loading && tunnels.length === 0"
        :icon="Connection"
        title="还没有隧道"
        description="创建 TCP 或 HTTP 隧道，把内网服务安全地暴露到公网。"
      >
        <el-button type="primary" @click="router.push('/tunnels/new')">新建隧道</el-button>
      </EmptyState>
    </section>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Connection, Plus, Refresh } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import StatusChip from '@/components/StatusChip.vue'
import EmptyState from '@/components/EmptyState.vue'
import { tunnelApi } from '@/api/tunnel'
import type { Tunnel } from '@/types'
import { useDevice } from '@/utils/device'

const router = useRouter()
const { isMobile } = useDevice()

const tunnels = ref<Tunnel[]>([])
const loading = ref(false)
const type = ref('')
const status = ref('')
const keyword = ref('')

async function load() {
  loading.value = true
  try {
    tunnels.value = await tunnelApi.list({
      type: type.value || undefined,
      status: status.value || undefined,
      keyword: keyword.value || undefined
    })
  } finally {
    loading.value = false
  }
}

async function toggle(tunnel: Tunnel) {
  if (tunnel.autoDisabled === 1) {
    ElMessage.warning('流量配额超限，调整配额或下月自动恢复')
    return
  }
  const next = tunnel.status === 'ENABLED' ? 'DISABLED' : 'ENABLED'
  await tunnelApi.setStatus(tunnel.id, next)
  ElMessage.info('状态已更新；客户端未启用 Agent 时需要重新拉取配置后才会生效')
  await load()
}

async function remove(tunnel: Tunnel) {
  try {
    await ElMessageBox.confirm(
      `确定删除隧道 ${tunnel.name} 吗？未启用 Agent 的客户端需要重新拉取配置才会断开。`,
      '删除隧道',
      { type: 'warning', confirmButtonText: '删除', confirmButtonClass: 'el-button--danger' }
    )
  } catch {
    return
  }
  await tunnelApi.remove(tunnel.id)
  ElMessage.success('隧道已删除')
  await load()
}

onMounted(load)
</script>

<style scoped>
.table-toolbar {
  margin-bottom: 16px;
}

.tunnel-name {
  font-weight: 600;
}

.nowrap {
  white-space: nowrap;
}

.access-address {
  word-break: break-all;
}

.status-sub {
  margin-top: 4px;
}

.quota-sub {
  color: var(--m3-warning);
}

.tooltip-wrap {
  display: inline-block;
}

.mobile-item-address {
  font-family: "JetBrains Mono", "SFMono-Regular", Consolas, monospace;
  font-size: 12px;
  word-break: break-all;
}
</style>
