<template>
  <div class="page-stack">
    <PageHeader title="系统运维" subtitle="证书、备份、磁盘与 frpc 分发">
      <el-button :icon="Refresh" :loading="loading" @click="loadAll">刷新</el-button>
    </PageHeader>

    <div class="grid-2">
      <section v-loading="loading" class="m3-card">
        <div class="card-head">
          <div>
            <div class="m3-title">系统证书</div>
            <div class="m3-label text-muted">admin 与泛域名 *.frp 的 HTTPS 证书</div>
          </div>
          <el-button
            type="primary"
            :loading="renewSubmitting || cert?.renewing"
            :disabled="!cert?.enabled || cert?.renewing"
            @click="renewCert"
          >
            {{ cert?.renewing ? '续期中…' : '立即续期' }}
          </el-button>
        </div>

        <div v-if="cert">
          <div class="cert-status-row">
            <el-tag :type="certTagType(cert.status)" effect="light" round>
              {{ certStatusLabel(cert.status) }}
            </el-tag>
            <span v-if="cert.exists && cert.daysLeft !== undefined" class="m3-label text-muted">
              {{ cert.daysLeft >= 0 ? `剩余 ${cert.daysLeft} 天` : `已过期 ${Math.abs(cert.daysLeft)} 天` }}
            </span>
          </div>
          <div v-if="cert.message" class="m3-label cert-message" :class="certToneClass(cert.status)">
            {{ cert.message }}
          </div>
          <div class="kv-list">
            <div v-if="cert.expiresAt" class="kv-row">
              <span>到期时间</span>
              <span>{{ formatTime(cert.expiresAt) }}</span>
            </div>
            <div v-if="cert.file" class="kv-row">
              <span>证书文件</span>
              <span class="mono">{{ cert.file }}</span>
            </div>
            <div v-if="cert.subject" class="kv-row">
              <span>Subject</span>
              <span class="mono">{{ cert.subject }}</span>
            </div>
            <div v-if="cert.issuer" class="kv-row">
              <span>Issuer</span>
              <span class="mono">{{ cert.issuer }}</span>
            </div>
            <div v-if="cert.domains?.length" class="kv-row">
              <span>覆盖域名</span>
              <span class="mono">{{ cert.domains.join(', ') }}</span>
            </div>
            <div v-if="cert.renewAt && cert.renewMessage" class="kv-row">
              <span>最近续期</span>
              <span>{{ formatTime(cert.renewAt) }} · {{ cert.renewMessage }}</span>
            </div>
          </div>
          <p v-if="!cert.enabled" class="m3-label text-dim cert-hint">
            证书自动化未启用；部署证书辅助脚本并在 env 中设置
            <span class="mono">DOMAIN_CERT_ENABLED=true</span> 后可在此查看和续期。
          </p>
          <p v-else class="m3-label text-dim cert-hint">
            续期由证书辅助脚本调用 acme.sh 完成；默认使用 /root/.acme.sh 已保存的 DNS-01 配置。
          </p>
        </div>
        <div v-else class="m3-label text-dim">加载中…</div>
      </section>

      <section v-loading="loading" class="m3-card">
        <div class="card-head">
          <div>
            <div class="m3-title">磁盘空间</div>
            <div class="m3-label text-muted">数据库所在磁盘</div>
          </div>
          <el-tag v-if="disk.totalBytes > 0" :type="diskTagType" effect="light" round>
            {{ disk.usedPercent.toFixed(1) }}%
          </el-tag>
        </div>

        <div v-if="disk.totalBytes > 0">
          <el-progress
            :percentage="Math.min(100, Math.round(disk.usedPercent))"
            :status="diskProgressStatus"
            :stroke-width="10"
          />
          <div class="kv-list">
            <div class="kv-row">
              <span>磁盘</span>
              <span class="mono">{{ disk.path || '—' }}</span>
            </div>
            <div class="kv-row">
              <span>总容量</span>
              <span>{{ formatBytes(disk.totalBytes) }}</span>
            </div>
            <div class="kv-row">
              <span>已使用</span>
              <span>{{ formatBytes(disk.usedBytes) }}</span>
            </div>
            <div class="kv-row">
              <span>可用</span>
              <span>{{ formatBytes(disk.usableBytes) }}</span>
            </div>
            <div class="kv-row">
              <span>检查时间</span>
              <span>{{ formatTime(disk.checkedAt) }}</span>
            </div>
          </div>
        </div>
        <div v-else class="m3-label text-dim">无法读取磁盘信息</div>
      </section>
    </div>

    <section v-loading="portsLoading" class="m3-card">
      <div class="card-head">
        <div>
          <div class="m3-title">本机端口占用</div>
          <div class="m3-label text-muted">
            平台所在服务器当前监听的 TCP 端口；创建或编辑本机节点、端口池时会自动校验冲突
          </div>
        </div>
        <el-button :icon="Refresh" :loading="portsLoading" @click="loadPorts">刷新</el-button>
      </div>

      <el-table :data="ports">
        <el-table-column label="端口" width="100">
          <template #default="{ row }">
            <span class="mono">{{ row.port }}</span>
          </template>
        </el-table-column>
        <el-table-column label="监听地址" min-width="180">
          <template #default="{ row }">
            <span class="mono">{{ row.address || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="进程" width="160">
          <template #default="{ row }">{{ row.process || '—' }}</template>
        </el-table-column>
        <el-table-column label="PID" width="100">
          <template #default="{ row }">{{ row.pid ?? '—' }}</template>
        </el-table-column>
      </el-table>

      <EmptyState
        v-if="!portsLoading && ports.length === 0"
        :icon="Monitor"
        title="未读取到监听端口"
        description="无法读取 ss 或 /proc/net/tcp 输出。"
      />
    </section>

    <section class="m3-card">
      <div class="card-head">
        <div>
          <div class="m3-title">数据库备份</div>
          <div class="m3-label text-muted">
            SQLite 在线备份，默认每日 03:00 自动执行并按保留策略清理；恢复会用备份覆盖当前数据库
          </div>
        </div>
        <el-button type="primary" :loading="backupCreating" @click="createBackup">立即备份</el-button>
      </div>

      <el-table v-loading="backupLoading" :data="backups">
        <el-table-column label="文件名" :min-width="isMobile ? 140 : 230">
          <template #default="{ row }">
            <span class="mono backup-name">{{ row.name }}</span>
          </template>
        </el-table-column>
        <el-table-column v-if="!isMobile" label="大小" width="110">
          <template #default="{ row }">{{ formatBytes(row.size) }}</template>
        </el-table-column>
        <el-table-column v-if="!isMobile" label="创建时间" width="170">
          <template #default="{ row }">
            <span class="nowrap">{{ formatTime(row.createdAt) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" :width="isMobile ? 170 : 200">
          <template #default="{ row }">
            <div class="table-actions">
              <el-button text size="small" :icon="Download" @click="downloadBackup(row)">下载</el-button>
              <el-button text size="small" type="warning" @click="restoreBackup(row)">恢复</el-button>
              <el-button text size="small" type="danger" @click="removeBackup(row)">删除</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <EmptyState
        v-if="!backupLoading && backups.length === 0"
        :icon="FolderOpened"
        title="还没有备份"
        description="点击「立即备份」生成第一份数据库快照。"
      />
    </section>

    <section class="m3-card">
      <div class="card-head">
        <div>
          <div class="m3-title">frpc 二进制</div>
          <div class="m3-label text-muted">
            供一键安装与 Agent 下载，上传后自动计算 SHA-256；Linux 需 ELF 文件，Windows 需 PE（MZ）文件
          </div>
        </div>
      </div>

      <div class="upload-row">
        <el-select v-model="binaryForm.os" style="width: 130px">
          <el-option label="Linux" value="linux" />
          <el-option label="Windows" value="windows" />
        </el-select>
        <el-select v-model="binaryForm.arch" style="width: 130px">
          <el-option label="amd64" value="amd64" />
          <el-option label="arm64" value="arm64" />
          <el-option label="arm" value="arm" />
        </el-select>
        <el-input
          v-model="binaryForm.version"
          placeholder="版本，留空用当前设置"
          style="width: 190px"
        />
        <input
          ref="fileInputRef"
          type="file"
          class="hidden-file"
          @change="onBinaryFileChange"
        />
        <el-button :icon="Upload" @click="chooseBinary">
          {{ binaryFile ? binaryFile.name : '选择文件' }}
        </el-button>
        <el-button type="primary" :loading="binaryUploading" :disabled="!binaryFile" @click="uploadBinary">
          上传
        </el-button>
      </div>

      <el-table v-loading="binaryLoading" :data="binaries">
        <el-table-column label="文件名" :min-width="isMobile ? 140 : 230">
          <template #default="{ row }">
            <div class="binary-name mono">{{ row.filename }}</div>
            <div class="binary-tags">
              <el-tag v-if="row.current" type="success" effect="light" round size="small">当前版本</el-tag>
              <el-tag v-if="row.os" effect="plain" round size="small">{{ row.os }}</el-tag>
              <el-tag v-if="row.arch" effect="plain" round size="small">{{ row.arch }}</el-tag>
            </div>
            <div v-if="isMobile" class="m3-label text-dim binary-mobile-size">
              {{ row.version }} · {{ formatBytes(row.size) }}
            </div>
          </template>
        </el-table-column>
        <el-table-column v-if="!isMobile" label="版本" width="100">
          <template #default="{ row }">{{ row.version || '—' }}</template>
        </el-table-column>
        <el-table-column v-if="!isMobile" label="大小" width="100">
          <template #default="{ row }">{{ formatBytes(row.size) }}</template>
        </el-table-column>
        <el-table-column label="SHA-256" :min-width="isMobile ? 120 : 210">
          <template #default="{ row }">
            <div class="sha-cell">
              <span class="mono sha-text" :title="row.sha256">{{ row.sha256 }}</span>
              <el-button text size="small" @click="copySha(row.sha256)">复制</el-button>
            </div>
          </template>
        </el-table-column>
        <el-table-column v-if="!isMobile" label="更新时间" width="170">
          <template #default="{ row }">
            <span class="nowrap">{{ formatTime(row.updatedAt) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" :width="isMobile ? 64 : 90">
          <template #default="{ row }">
            <div class="table-actions">
              <el-button text size="small" type="danger" @click="removeBinary(row)">删除</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <EmptyState
        v-if="!binaryLoading && binaries.length === 0"
        :icon="Box"
        title="还没有 frpc 二进制"
        description="上传对应系统与架构的 frpc 后，客户端即可一键安装或交给 Agent 下载。"
      />
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Box, Download, FolderOpened, Monitor, Refresh, Upload } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
import { backupApi, binaryApi, systemApi } from '@/api/ops'
import type { BackupFile, FrpcBinaryInfo, HostPortInfo, SystemStatus } from '@/types'
import { copyText, formatBytes, formatTime } from '@/utils/format'
import { useDevice } from '@/utils/device'

const { isMobile } = useDevice()
const loading = ref(false)
const status = ref<SystemStatus | null>(null)
const renewSubmitting = ref(false)
let certPollTimer: number | undefined

const backups = ref<BackupFile[]>([])
const backupLoading = ref(false)
const backupCreating = ref(false)

const ports = ref<HostPortInfo[]>([])
const portsLoading = ref(false)

const binaries = ref<FrpcBinaryInfo[]>([])
const binaryLoading = ref(false)
const binaryUploading = ref(false)
const binaryForm = reactive({ os: 'linux', arch: 'amd64', version: '' })
const binaryFile = ref<File | null>(null)
const fileInputRef = ref<HTMLInputElement | null>(null)

const cert = computed(() => status.value?.cert ?? null)
const disk = computed(
  () =>
    status.value?.disk ?? {
      path: '',
      totalBytes: 0,
      usableBytes: 0,
      usedBytes: 0,
      usedPercent: 0,
      checkedAt: 0
    }
)
const diskTagType = computed(() => {
  if (disk.value.usedPercent >= 85) return 'danger'
  if (disk.value.usedPercent >= 75) return 'warning'
  return 'success'
})
const diskProgressStatus = computed(() => {
  if (disk.value.usedPercent >= 85) return 'exception'
  if (disk.value.usedPercent >= 75) return 'warning'
  return 'success'
})

function certStatusLabel(state?: string) {
  switch (state) {
    case 'OK':
      return '正常'
    case 'EXPIRING':
      return '即将到期'
    case 'EXPIRED':
      return '已过期'
    case 'MISSING':
      return '证书缺失'
    case 'ERROR':
      return '状态异常'
    case 'RENEWING':
      return '续期中'
    case 'DISABLED':
      return '未启用'
    default:
      return state || '未知'
  }
}

function certTagType(state?: string): 'success' | 'warning' | 'danger' | 'info' {
  switch (state) {
    case 'OK':
      return 'success'
    case 'EXPIRING':
    case 'RENEWING':
      return 'warning'
    case 'EXPIRED':
    case 'MISSING':
    case 'ERROR':
      return 'danger'
    default:
      return 'info'
  }
}

function certToneClass(state?: string) {
  if (state === 'OK') return 'tone-ok'
  if (state === 'EXPIRING' || state === 'RENEWING') return 'tone-warn'
  if (state === 'EXPIRED' || state === 'MISSING' || state === 'ERROR') return 'tone-danger'
  return 'text-dim'
}

async function loadSystem(silent = false) {
  if (!silent) loading.value = true
  try {
    status.value = await systemApi.status()
    if (status.value.cert?.renewing) {
      scheduleCertPoll()
    } else {
      clearCertPoll()
    }
  } finally {
    if (!silent) loading.value = false
  }
}

function scheduleCertPoll() {
  if (certPollTimer) return
  certPollTimer = window.setTimeout(async () => {
    certPollTimer = undefined
    await loadSystem(true)
  }, 1500)
}

function clearCertPoll() {
  if (certPollTimer) {
    window.clearTimeout(certPollTimer)
    certPollTimer = undefined
  }
}

async function renewCert() {
  try {
    await ElMessageBox.confirm(
      '将执行系统证书辅助脚本续期（acme.sh）并 reload Nginx，确定继续吗？',
      '续期系统证书',
      { type: 'warning' }
    )
  } catch {
    return
  }
  renewSubmitting.value = true
  try {
    const result = await systemApi.renewCert()
    if (status.value) {
      status.value = { ...status.value, cert: result }
    }
    ElMessage.info('已开始续期，请稍候')
    scheduleCertPoll()
  } finally {
    renewSubmitting.value = false
  }
}

async function loadBackups(silent = false) {
  if (!silent) backupLoading.value = true
  try {
    backups.value = await backupApi.list()
  } finally {
    if (!silent) backupLoading.value = false
  }
}

async function loadPorts() {
  portsLoading.value = true
  try {
    ports.value = await systemApi.ports()
  } finally {
    portsLoading.value = false
  }
}

async function createBackup() {
  backupCreating.value = true
  try {
    const file = await backupApi.create()
    ElMessage.success(`备份已创建：${file.name}`)
    await loadBackups()
  } finally {
    backupCreating.value = false
  }
}

async function downloadBackup(file: BackupFile) {
  await backupApi.download(file.name)
  ElMessage.success('已开始下载')
}

async function restoreBackup(file: BackupFile) {
  let confirm = ''
  try {
    const result = (await ElMessageBox.prompt(
      `恢复会用备份 ${file.name} 覆盖当前数据库，之后产生的数据将丢失。请输入 RESTORE 确认：`,
      '恢复数据库',
      {
        type: 'warning',
        confirmButtonText: '恢复',
        confirmButtonClass: 'el-button--danger',
        inputPlaceholder: 'RESTORE',
        inputValidator: (value) => value === 'RESTORE' || '请输入 RESTORE'
      }
    )) as { value: string }
    confirm = result.value
  } catch {
    return
  }
  await backupApi.restore(file.name, confirm)
  ElMessage.success('数据库已恢复，请刷新页面')
  await loadAll()
}

async function removeBackup(file: BackupFile) {
  try {
    await ElMessageBox.confirm(
      `确定删除备份 ${file.name} 吗？删除后无法恢复。`,
      '删除备份',
      { type: 'warning', confirmButtonText: '删除', confirmButtonClass: 'el-button--danger' }
    )
  } catch {
    return
  }
  await backupApi.remove(file.name)
  ElMessage.success('备份已删除')
  await loadBackups()
}

async function loadBinaries() {
  binaryLoading.value = true
  try {
    binaries.value = await binaryApi.list()
  } finally {
    binaryLoading.value = false
  }
}

function chooseBinary() {
  fileInputRef.value?.click()
}

function onBinaryFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  binaryFile.value = input.files?.[0] ?? null
}

async function uploadBinary() {
  if (!binaryFile.value) {
    ElMessage.warning('请选择文件')
    return
  }
  binaryUploading.value = true
  try {
    const result = await binaryApi.upload(
      binaryFile.value,
      binaryForm.os,
      binaryForm.arch,
      binaryForm.version
    )
    ElMessage.success(`已上传 ${result.filename}`)
    binaryFile.value = null
    if (fileInputRef.value) {
      fileInputRef.value.value = ''
    }
    await loadBinaries()
  } finally {
    binaryUploading.value = false
  }
}

async function removeBinary(item: FrpcBinaryInfo) {
  try {
    await ElMessageBox.confirm(
      `确定删除 ${item.filename} 吗？删除后对应架构的一键安装可能失败。`,
      '删除 frpc 二进制',
      { type: 'warning', confirmButtonText: '删除', confirmButtonClass: 'el-button--danger' }
    )
  } catch {
    return
  }
  await binaryApi.remove(item.filename)
  ElMessage.success('二进制已删除')
  await loadBinaries()
}

async function copySha(value: string) {
  await copyText(value)
  ElMessage.success('已复制')
}

async function loadAll() {
  loading.value = true
  try {
    await Promise.all([loadSystem(true), loadBackups(true), loadBinaries(), loadPorts()])
    if (status.value?.cert?.renewing) {
      scheduleCertPoll()
    }
  } finally {
    loading.value = false
  }
}

onMounted(loadAll)

onBeforeUnmount(clearCertPoll)
</script>

<style scoped>
.card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.cert-status-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}

.cert-message {
  margin: 0 0 12px;
  line-height: 1.6;
}

.tone-ok {
  color: var(--m3-success);
}

.tone-warn {
  color: var(--m3-warning);
}

.tone-danger {
  color: var(--m3-error);
}

.cert-hint {
  margin: 12px 0 0;
  line-height: 1.6;
}

.kv-list {
  display: flex;
  flex-direction: column;
  margin-top: 12px;
}

.kv-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding: 10px 0;
  border-bottom: 1px solid var(--m3-surface-container-high);
  font-size: 13px;
}

.kv-row:last-child {
  border-bottom: none;
}

.kv-row > span:first-child {
  flex: none;
  color: var(--m3-on-surface-variant);
}

.kv-row > span:last-child {
  text-align: right;
  word-break: break-all;
  line-height: 1.5;
}

.upload-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 16px;
}

.hidden-file {
  display: none;
}

.binary-name {
  font-weight: 600;
  word-break: break-all;
}

.binary-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}

.binaries .binary-mobile-size,
.binary-mobile-size {
  margin-top: 6px;
}

.backup-name {
  font-size: 12px;
  word-break: break-all;
}

.sha-cell {
  display: flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
}

.sha-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 12px;
}
</style>
