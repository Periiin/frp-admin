<template>
  <div class="page-stack">
    <PageHeader title="告警" subtitle="节点、隧道、证书、备份与系统异常">
      <div class="toolbar">
        <span class="status-chip status-chip--warning">未处理 {{ openCount }}</span>
        <el-button :icon="Refresh" @click="load()">刷新</el-button>
      </div>
    </PageHeader>

    <section class="m3-card">
      <div class="toolbar table-toolbar">
        <el-select v-model="status" placeholder="全部状态" clearable style="width: 140px" @change="load(1)">
          <el-option label="未处理" value="OPEN" />
          <el-option label="已关闭" value="CLOSED" />
        </el-select>
        <el-select v-model="type" placeholder="全部类型" clearable style="width: 180px" @change="load(1)">
          <el-option label="节点离线" value="NODE_OFFLINE" />
          <el-option label="隧道离线" value="TUNNEL_OFFLINE" />
          <el-option label="流量超限" value="TRAFFIC_THRESHOLD" />
          <el-option label="流量配额" value="QUOTA_EXCEEDED" />
          <el-option label="Agent 离线" value="AGENT_OFFLINE" />
          <el-option label="证书提醒" value="CERT_EXPIRY" />
          <el-option label="证书签发失败" value="CERT_ISSUE_FAILED" />
          <el-option label="证书续期失败" value="CERT_RENEW_FAILED" />
          <el-option label="磁盘空间" value="DISK_USAGE" />
          <el-option label="备份失败" value="BACKUP_FAILED" />
          <el-option label="备份过期" value="BACKUP_STALE" />
        </el-select>
        <el-button @click="load(1)">筛选</el-button>
        <div class="spacer"></div>
        <span class="m3-label text-dim">共 {{ total }} 条</span>
      </div>

      <div v-if="isMobile" v-loading="loading" class="mobile-list">
        <div v-for="row in events" :key="row.id" class="mobile-item">
          <div class="mobile-item-head">
            <div class="mobile-item-title">{{ row.title }}</div>
            <el-tag :type="levelTag(row.level)" effect="light" round size="small">
              {{ alertLevelLabel(row.level) }}
            </el-tag>
          </div>
          <div v-if="row.message" class="mobile-item-text">{{ row.message }}</div>
          <div class="mobile-item-meta">
            <span>{{ alertTypeLabel(row.type) }}</span>
            <span v-if="row.targetType">
              {{ targetLabel(row.targetType) }}<template v-if="row.targetId"> #{{ row.targetId }}</template>
            </span>
            <span>{{ formatTime(row.createdAt) }}</span>
          </div>
          <div class="mobile-item-foot">
            <div class="mobile-item-meta">
              <StatusChip :status="row.status" />
              <span>通知：{{ notifyStatusLabel(row.notifyStatus) }}</span>
            </div>
            <el-button
              v-if="row.status === 'OPEN'"
              size="small"
              type="primary"
              plain
              @click="resolve(row)"
            >
              处理
            </el-button>
          </div>
        </div>
      </div>

      <el-table v-else v-loading="loading" :data="events">
        <el-table-column label="时间" width="170">
          <template #default="{ row }">
            <span class="nowrap">{{ formatTime(row.createdAt) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="级别" width="90">
          <template #default="{ row }">
            <el-tag :type="levelTag(row.level)" effect="light" round>
              {{ alertLevelLabel(row.level) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="130">
          <template #default="{ row }">
            <span class="nowrap">{{ alertTypeLabel(row.type) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="对象" width="140">
          <template #default="{ row }">
            <span class="nowrap">
              {{ targetLabel(row.targetType) }}<template v-if="row.targetId"> #{{ row.targetId }}</template>
            </span>
          </template>
        </el-table-column>
        <el-table-column label="告警" min-width="240">
          <template #default="{ row }">
            <div class="alert-title">{{ row.title }}</div>
            <div class="m3-label text-muted alert-message">{{ row.message || '—' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <StatusChip :status="row.status" />
          </template>
        </el-table-column>
        <el-table-column label="通知" width="100">
          <template #default="{ row }">
            <span class="nowrap">{{ notifyStatusLabel(row.notifyStatus) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="90">
          <template #default="{ row }">
            <div class="table-actions">
              <el-button v-if="row.status === 'OPEN'" text size="small" @click="resolve(row)">
                处理
              </el-button>
              <span v-else class="m3-label text-dim">—</span>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <EmptyState
        v-if="!loading && events.length === 0"
        :icon="Bell"
        title="暂无告警"
        description="节点离线、隧道断开或流量超限时会在这里记录，并按配置发送通知。"
      />

      <div class="pager">
        <el-pagination
          v-model:current-page="page"
          :page-size="size"
          :total="total"
          layout="prev, pager, next"
          @current-change="load"
        />
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Bell, Refresh } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import StatusChip from '@/components/StatusChip.vue'
import EmptyState from '@/components/EmptyState.vue'
import { alertApi } from '@/api/alert'
import type { AlertEvent } from '@/types'
import { formatTime } from '@/utils/format'
import { alertLevelLabel, alertTypeLabel, notifyStatusLabel, targetLabel } from '@/utils/labels'
import { useDevice } from '@/utils/device'

const events = ref<AlertEvent[]>([])
const total = ref(0)
const openCount = ref(0)
const page = ref(1)
const size = 20
const status = ref('')
const type = ref('')
const loading = ref(false)
const { isMobile } = useDevice()

async function load(targetPage = page.value) {
  page.value = targetPage
  loading.value = true
  try {
    const [pageResult, summary] = await Promise.all([
      alertApi.page({
        page: page.value,
        size,
        status: status.value || undefined,
        type: type.value || undefined
      }),
      alertApi.summary()
    ])
    events.value = pageResult.list
    total.value = pageResult.total
    openCount.value = summary.openCount
  } finally {
    loading.value = false
  }
}

async function resolve(event: AlertEvent) {
  try {
    await ElMessageBox.confirm(
      `确认将告警「${event.title}」标记为已处理吗？`,
      '处理告警',
      { type: 'warning' }
    )
  } catch {
    return
  }
  await alertApi.resolve(event.id)
  ElMessage.success('告警已处理')
  await load()
}

function levelTag(level: string): 'danger' | 'warning' | 'info' {
  if (level === 'CRITICAL') return 'danger'
  if (level === 'WARNING') return 'warning'
  return 'info'
}

onMounted(() => load(1))
</script>

<style scoped>
.table-toolbar {
  margin-bottom: 16px;
}

.alert-title {
  font-weight: 600;
}

.alert-message {
  margin-top: 4px;
  line-height: 1.5;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 16px;
}
</style>
