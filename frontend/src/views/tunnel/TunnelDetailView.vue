<template>
  <div v-loading="loading" class="page-stack">
    <PageHeader
      :title="tunnel?.name || '隧道详情'"
      :subtitle="tunnel ? `${tunnel.type} · ${tunnel.clientName || ''}` : ''"
    >
      <el-button :icon="ArrowLeft" @click="router.push('/tunnels')">返回</el-button>
      <el-button :disabled="!tunnel || tunnel?.autoDisabled === 1" @click="toggleStatus">
        {{ tunnel?.status === 'ENABLED' ? '禁用' : '启用' }}
      </el-button>
      <el-button :icon="Edit" :disabled="!tunnel" @click="openEdit">编辑</el-button>
      <el-button type="danger" plain :disabled="!tunnel" @click="remove">删除</el-button>
    </PageHeader>

    <el-alert
      v-if="tunnel?.autoDisabled === 1"
      type="warning"
      :closable="false"
      show-icon
      :title="tunnel.disabledReason || '该隧道因流量配额超限被自动停用'"
    />

    <section v-if="tunnel" class="m3-card">
      <div class="detail-meta">
        <div class="meta-item">
          <span class="m3-label text-dim">运行状态</span>
          <StatusChip :status="tunnel.runtimeStatus" />
        </div>
        <div class="meta-item">
          <span class="m3-label text-dim">启用状态</span>
          <StatusChip :status="tunnel.status" />
        </div>
        <div class="meta-item">
          <span class="m3-label text-dim">客户端</span>
          <router-link :to="`/clients/${tunnel.clientId}`" class="link">
            {{ tunnel.clientName || '—' }}
          </router-link>
        </div>
        <div class="meta-item">
          <span class="m3-label text-dim">节点</span>
          <span>{{ tunnel.nodeName || '—' }}</span>
        </div>
      </div>
    </section>

    <div class="grid-2">
      <section v-if="tunnel" class="m3-card">
        <div class="m3-title">访问信息</div>
        <div class="info-list">
          <div class="info-row">
            <span>公网入口</span>
            <div class="info-value">
              <span class="mono">{{ tunnel.accessAddress || '—' }}</span>
              <el-button text size="small" @click="copy(tunnel.accessAddress || '')">复制</el-button>
            </div>
          </div>
          <div class="info-row">
            <span>本地服务</span>
            <span class="mono">{{ tunnel.localIp }}:{{ tunnel.localPort }}</span>
          </div>
          <div v-if="tunnel.type === 'TCP'" class="info-row">
            <span>远程端口</span>
            <span class="mono">{{ tunnel.remotePort }}</span>
          </div>
          <div v-else class="info-row">
            <span>子域名</span>
            <span class="mono">{{ tunnel.subdomain }}</span>
          </div>
          <div class="info-row">
            <span>加密 / 压缩</span>
            <span>{{ tunnel.encryption ? '加密' : '不加密' }} · {{ tunnel.compression ? '压缩' : '不压缩' }}</span>
          </div>
          <div class="info-row">
            <span>带宽限制</span>
            <span>{{ tunnel.bandwidthLimit || '继承用户默认' }}</span>
          </div>
          <div class="info-row">
            <span>代理名</span>
            <span class="mono">{{ tunnel.proxyName }}</span>
          </div>
          <div class="info-row">
            <span>创建时间</span>
            <span>{{ formatTime(tunnel.createdAt) }}</span>
          </div>
          <div class="info-row">
            <span>最近在线</span>
            <span>{{ relativeTime(tunnel.lastOnlineAt) }}</span>
          </div>
          <div v-if="tunnel.remark" class="info-row">
            <span>备注</span>
            <span>{{ tunnel.remark }}</span>
          </div>
        </div>
      </section>

      <section v-if="tunnel" class="m3-card">
        <div class="m3-title">生效配置</div>
        <p class="m3-body text-muted config-note">
          该隧道会写入客户端「{{ tunnel.clientName }}」的 frpc.toml。客户端未启用 Agent 时，
          修改后需要重新拉取配置或执行 <span class="mono">frpc reload</span> 才会生效。
        </p>
        <el-alert
          type="info"
          :closable="false"
          title="手动模式下禁用/删除不会立即断开已运行的 frpc；客户端启用 Agent 时会在约 30 秒内自动应用。"
        />
        <div class="toolbar config-buttons">
          <el-button :icon="View" @click="previewClientConfig">查看客户端配置</el-button>
          <el-button @click="router.push(`/clients/${tunnel.clientId}`)">打开客户端</el-button>
        </div>
      </section>
    </div>

    <section class="m3-card">
      <div class="card-head">
        <div>
          <div class="m3-title">流量趋势</div>
          <div class="m3-label text-muted">5 分钟采样，跨天重置</div>
        </div>
        <div class="range-buttons">
          <el-button
            v-for="item in ranges"
            :key="item.value"
            size="small"
            :type="trafficRange === item.value ? 'primary' : ''"
            @click="setRange(item.value)"
          >
            {{ item.label }}
          </el-button>
        </div>
      </div>
      <div v-loading="trafficLoading">
        <TrafficChart v-if="hasTraffic" :points="chartPoints" />
        <EmptyState
          v-else
          :icon="DataLine"
          title="暂无流量数据"
          description="隧道产生流量后，这里会显示上行/下行趋势。"
        />
      </div>
    </section>

    <el-dialog v-model="editVisible" title="编辑隧道" width="560px">
      <el-form label-position="top">
        <div class="form-grid">
          <el-form-item label="隧道名称">
            <el-input v-model="editForm.name" />
          </el-form-item>
          <el-form-item label="本地端口">
            <el-input-number v-model="editForm.localPort" :min="1" :max="65535" controls-position="right" style="width: 100%" />
          </el-form-item>
        </div>
        <el-form-item label="本地地址">
          <el-input v-model="editForm.localIp" />
        </el-form-item>
        <div v-if="tunnel?.type === 'TCP'" class="form-grid">
          <el-form-item label="远程端口">
            <el-input-number v-model="editForm.remotePort" :min="1" :max="65535" controls-position="right" style="width: 100%" />
          </el-form-item>
        </div>
        <el-form-item v-else label="子域名">
          <el-input v-model="editForm.subdomain" placeholder="留空保持当前值" />
        </el-form-item>
        <div class="form-grid">
          <el-form-item label="加密">
            <el-switch v-model="editForm.encryption" />
          </el-form-item>
          <el-form-item label="压缩">
            <el-switch v-model="editForm.compression" />
          </el-form-item>
        </div>
        <el-form-item label="带宽限制">
          <el-input v-model="editForm.bandwidthLimit" placeholder="如 2MB，留空继承用户默认带宽" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="editForm.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="configVisible" title="客户端 frpc.toml" width="760px">
      <pre v-loading="configLoading" class="config-pre">{{ configContent }}</pre>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, DataLine, Edit, View } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import StatusChip from '@/components/StatusChip.vue'
import EmptyState from '@/components/EmptyState.vue'
import TrafficChart from '@/components/TrafficChart.vue'
import { tunnelApi } from '@/api/tunnel'
import { clientApi } from '@/api/client'
import type { ChartPoint, Tunnel, TunnelTrafficPoint } from '@/types'
import { copyText, formatTime, relativeTime } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const tunnelId = Number(route.params.id)

const loading = ref(true)
const tunnel = ref<Tunnel | null>(null)

const editVisible = ref(false)
const saving = ref(false)
const editForm = reactive({
  name: '',
  localIp: '',
  localPort: 1,
  remotePort: undefined as number | undefined,
  subdomain: '',
  encryption: true,
  compression: false,
  bandwidthLimit: '',
  remark: ''
})

const configVisible = ref(false)
const configLoading = ref(false)
const configContent = ref('')

const ranges = [
  { value: '24h' as const, label: '24 小时' },
  { value: '7d' as const, label: '7 天' },
  { value: '30d' as const, label: '30 天' }
]
const trafficRange = ref<'24h' | '7d' | '30d'>('24h')
const trafficLoading = ref(false)
const traffic = ref<TunnelTrafficPoint[]>([])
const chartPoints = computed<ChartPoint[]>(() =>
  traffic.value.map((point) => ({
    label: trafficRange.value === '24h'
      ? formatTime(point.time, 'HH:mm')
      : formatTime(point.time, 'MM-DD'),
    inBytes: point.inBytes,
    outBytes: point.outBytes
  }))
)
const hasTraffic = computed(() =>
  traffic.value.some((point) => point.inBytes > 0 || point.outBytes > 0)
)

async function loadTraffic() {
  trafficLoading.value = true
  try {
    traffic.value = await tunnelApi.traffic(tunnelId, trafficRange.value)
  } finally {
    trafficLoading.value = false
  }
}

function setRange(range: '24h' | '7d' | '30d') {
  if (trafficRange.value === range) return
  trafficRange.value = range
  loadTraffic()
}

async function load() {
  loading.value = true
  try {
    tunnel.value = await tunnelApi.get(tunnelId)
  } finally {
    loading.value = false
  }
}

function openEdit() {
  if (!tunnel.value) return
  editForm.name = tunnel.value.name
  editForm.localIp = tunnel.value.localIp
  editForm.localPort = tunnel.value.localPort
  editForm.remotePort = tunnel.value.remotePort ?? undefined
  editForm.subdomain = tunnel.value.subdomain ?? ''
  editForm.encryption = tunnel.value.encryption === 1
  editForm.compression = tunnel.value.compression === 1
  editForm.bandwidthLimit = tunnel.value.bandwidthLimit ?? ''
  editForm.remark = tunnel.value.remark ?? ''
  editVisible.value = true
}

async function saveEdit() {
  if (!tunnel.value) return
  if (!editForm.name.trim()) {
    ElMessage.warning('请输入隧道名称')
    return
  }
  if (!editForm.localIp.trim()) {
    ElMessage.warning('请输入本地地址')
    return
  }
  if (tunnel.value.type === 'TCP' && !editForm.remotePort) {
    ElMessage.warning('请输入远程端口')
    return
  }

  saving.value = true
  try {
    await tunnelApi.update(tunnel.value.id, {
      name: editForm.name.trim(),
      localIp: editForm.localIp.trim(),
      localPort: editForm.localPort,
      remotePort: tunnel.value.type === 'TCP' ? (editForm.remotePort ?? null) : null,
      subdomain: tunnel.value.type === 'HTTP' ? (editForm.subdomain.trim() || null) : null,
      encryption: editForm.encryption,
      compression: editForm.compression,
      bandwidthLimit: editForm.bandwidthLimit.trim() || null,
      remark: editForm.remark.trim() || null
    })
    ElMessage.success('隧道已更新')
    editVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function toggleStatus() {
  if (!tunnel.value) return
  if (tunnel.value.autoDisabled === 1) {
    ElMessage.warning('流量配额超限，调整配额或下月自动恢复')
    return
  }
  const next = tunnel.value.status === 'ENABLED' ? 'DISABLED' : 'ENABLED'
  try {
    await ElMessageBox.confirm(
      next === 'DISABLED'
        ? '禁用后重新生成的配置会移除该隧道。未启用 Agent 的客户端需要重新拉取配置才会断开。确定继续吗？'
        : '启用后重新生成的配置会包含该隧道。未启用 Agent 的客户端需要重新拉取配置才会生效。确定继续吗？',
      next === 'DISABLED' ? '禁用隧道' : '启用隧道',
      { type: 'warning' }
    )
  } catch {
    return
  }
  await tunnelApi.setStatus(tunnel.value.id, next)
  ElMessage.info('状态已更新；客户端未启用 Agent 时需要重新拉取配置才会生效')
  await load()
}

async function remove() {
  if (!tunnel.value) return
  try {
    await ElMessageBox.confirm(
      `确定删除隧道 ${tunnel.value.name} 吗？已运行的客户端需要重新拉取配置才会断开。`,
      '删除隧道',
      { type: 'warning', confirmButtonText: '删除', confirmButtonClass: 'el-button--danger' }
    )
  } catch {
    return
  }
  await tunnelApi.remove(tunnel.value.id)
  ElMessage.success('隧道已删除')
  await router.push('/tunnels')
}

async function previewClientConfig() {
  if (!tunnel.value) return
  configLoading.value = true
  configVisible.value = true
  try {
    const result = await clientApi.config(tunnel.value.clientId)
    configContent.value = result.content
  } finally {
    configLoading.value = false
  }
}

async function copy(value: string) {
  if (!value) return
  await copyText(value)
  ElMessage.success('已复制')
}

onMounted(() => {
  if (!Number.isFinite(tunnelId)) {
    router.replace('/tunnels')
    return
  }
  load()
  loadTraffic()
})
</script>

<style scoped>
.detail-meta {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

.meta-item {
  display: flex;
  flex-direction: column;
  gap: 8px;
  align-items: flex-start;
}

.link {
  color: var(--m3-primary);
  text-decoration: none;
  font-weight: 500;
}

.link:hover {
  text-decoration: underline;
}

.info-list {
  margin-top: 16px;
  display: flex;
  flex-direction: column;
}

.info-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 12px 0;
  border-bottom: 1px solid var(--m3-surface-container-high);
  font-size: 14px;
}

.info-row:last-child {
  border-bottom: none;
}

.info-row > span:first-child {
  color: var(--m3-on-surface-variant);
}

.info-value {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.info-value .mono {
  word-break: break-all;
}

.config-note {
  margin: 12px 0 16px;
  line-height: 1.7;
}

.config-buttons {
  margin-top: 16px;
}

.card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.range-buttons {
  display: flex;
  gap: 8px;
}

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
}

@media (max-width: 900px) {
  .detail-meta {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 560px) {
  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
