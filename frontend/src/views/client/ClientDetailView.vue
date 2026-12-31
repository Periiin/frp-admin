<template>
  <div v-loading="loading" class="page-stack">
    <PageHeader
      :title="client?.name || '客户端详情'"
      :subtitle="client ? `${client.nodeName || '未绑定节点'}${client.username ? ' · ' + client.username : ''}` : ''"
    >
      <el-button :icon="ArrowLeft" @click="router.push('/clients')">返回</el-button>
      <el-button
        type="primary"
        :icon="Plus"
        :disabled="!client"
        @click="router.push({ path: '/tunnels/new', query: { clientId: client?.id } })"
      >
        新建隧道
      </el-button>
      <el-button type="danger" plain :disabled="!client" @click="removeClient">删除</el-button>
    </PageHeader>

    <section v-if="client" class="m3-card">
      <div class="client-meta">
        <div class="meta-item">
          <span class="m3-label text-dim">状态</span>
          <StatusChip :status="client.status" />
        </div>
        <div class="meta-item">
          <span class="m3-label text-dim">节点</span>
          <span>{{ client.nodeName || '—' }}</span>
        </div>
        <div class="meta-item">
          <span class="m3-label text-dim">隧道</span>
          <span>{{ client.tunnelCount }} 条 · 在线 {{ client.onlineTunnelCount }}</span>
        </div>
        <div class="meta-item">
          <span class="m3-label text-dim">最近活跃</span>
          <span>{{ relativeTime(client.lastSeenAt) }}</span>
        </div>
      </div>
    </section>

    <section v-if="client" class="m3-card">
      <div class="card-head">
        <div>
          <div class="m3-title">Agent 自动下发</div>
          <div class="m3-label text-muted">启用后平台变更会在 30 秒内自动应用到客户端</div>
        </div>
        <div class="toolbar">
          <template v-if="client.agentEnabled">
            <el-button :loading="agentTokenLoading" @click="generateAgentToken">
              重新生成安装命令
            </el-button>
            <el-button type="danger" plain :loading="agentDisabling" @click="disableAgent">
              停用 Agent
            </el-button>
          </template>
          <el-button
            v-else
            type="primary"
            :loading="agentTokenLoading"
            @click="generateAgentToken"
          >
            启用 Agent
          </el-button>
        </div>
      </div>

      <div v-if="client.agentEnabled" class="agent-grid">
        <div class="agent-item">
          <span class="m3-label text-dim">最近心跳</span>
          <span>{{ relativeTime(client.lastSeenAt) }}</span>
        </div>
        <div class="agent-item">
          <span class="m3-label text-dim">最近应用</span>
          <span>{{ formatTime(client.agentAppliedAt) }}</span>
        </div>
        <div class="agent-item">
          <span class="m3-label text-dim">frpc 版本</span>
          <span>{{ client.version || '—' }}</span>
        </div>
        <div class="agent-item">
          <span class="m3-label text-dim">最近结果</span>
          <span>{{ client.agentMessage || '等待首次下发' }}</span>
        </div>
      </div>
      <p v-else class="m3-body text-muted agent-hint">
        Agent 是安装在客户端上的轻量脚本（Linux shell / Windows PowerShell），每 30 秒拉取一次配置。启用后，
        隧道启停、删除、配额停用等变更会自动应用，无需用户手动 reload。
      </p>
    </section>

    <div class="grid-2">
      <section class="m3-card">
        <div class="card-head">
          <div>
            <div class="m3-title">安装与配置</div>
            <div class="m3-label text-muted">在客户端机器上执行一键安装</div>
          </div>
          <el-button :icon="Key" :loading="tokenLoading" :disabled="!client" @click="generateToken">
            生成安装命令
          </el-button>
        </div>

        <div v-if="command" class="install-block">
          <div class="m3-label text-dim">安装命令 · {{ formatTime(tokenExpiresAt) }} 过期</div>
          <pre class="command-pre">{{ command }}</pre>
          <div class="toolbar">
            <el-button text size="small" @click="copy(command)">复制命令</el-button>
          </div>
        </div>
        <EmptyState
          v-else
          :icon="Key"
          title="生成安装命令"
          description="命令包含短期 token，默认 10 分钟内有效，最多使用 5 次。"
        />

        <el-alert
          v-if="enabledTunnelCount === 0"
          type="warning"
          :closable="false"
          show-icon
          title="当前没有启用中的隧道，下载的 frpc.toml 连接成功后不会转发任何服务。请先新建或启用一条隧道。"
          class="no-tunnel-alert"
        />

        <div class="toolbar config-actions">
          <el-button :icon="View" :disabled="!client" @click="previewConfig">预览 frpc.toml</el-button>
          <el-button :icon="Download" :disabled="!client" @click="downloadConfig">下载配置</el-button>
        </div>
        <div class="m3-label text-dim binary-hint">
          <template v-if="client?.agentEnabled">
            Agent 已启用，平台变更会自动下发；手动命令可用于首次安装或重装。
          </template>
          <template v-else>
            一键安装会从平台下载 frpc 二进制；管理员需把对应系统/架构的 frpc 放到 data/bin（Linux 如 frpc-0.63.0-amd64，Windows 如 frpc-0.63.0-windows-amd64.exe）。
          </template>
        </div>
      </section>

      <section class="m3-card">
        <div class="card-head">
          <div class="m3-title">该客户端的隧道</div>
          <el-button
            text
            size="small"
            :disabled="!client"
            @click="router.push({ path: '/tunnels/new', query: { clientId: client?.id } })"
          >
            新建
          </el-button>
        </div>

        <div v-if="tunnels.length" class="tunnel-list">
          <router-link v-for="tunnel in tunnels" :key="tunnel.id" :to="`/tunnels/${tunnel.id}`" class="tunnel-row">
            <div class="tunnel-main">
              <div class="tunnel-name">
                {{ tunnel.name }}
                <span class="type-tag">{{ tunnel.type }}</span>
              </div>
              <div class="m3-label text-muted mono">{{ tunnel.accessAddress || '—' }}</div>
            </div>
            <StatusChip :status="tunnel.runtimeStatus" />
          </router-link>
        </div>
        <EmptyState
          v-else
          :icon="Connection"
          title="还没有隧道"
          description="创建 TCP 或 HTTP 隧道后，配置会自动出现在 frpc.toml 中。"
        >
          <el-button
            type="primary"
            :disabled="!client"
            @click="router.push({ path: '/tunnels/new', query: { clientId: client?.id } })"
          >
            新建隧道
          </el-button>
        </EmptyState>
      </section>
    </div>

    <el-dialog v-model="configVisible" title="frpc.toml 预览" width="760px">
      <pre class="config-pre">{{ configContent }}</pre>
      <template #footer>
        <el-button @click="configVisible = false">关闭</el-button>
        <el-button type="primary" @click="copy(configContent)">复制</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="agentDialogVisible" title="Agent 安装命令" width="640px">
      <el-alert
        type="warning"
        :closable="false"
        title="命令包含长期 Agent Token，只显示一次。重新生成会使旧 Agent 失效。"
      />
      <div class="agent-command-block">
        <div class="m3-label text-dim">Linux（systemd，root 执行）</div>
        <pre class="command-pre">{{ agentCommand }}</pre>
        <el-button text size="small" @click="copy(agentCommand)">复制 Linux 命令</el-button>
      </div>
      <div class="agent-command-block">
        <div class="m3-label text-dim">Windows（管理员 PowerShell）</div>
        <pre class="command-pre">{{ agentWindowsCommand }}</pre>
        <el-button text size="small" @click="copy(agentWindowsCommand)">复制 Windows 命令</el-button>
      </div>
      <template #footer>
        <el-button @click="agentDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, Connection, Download, Key, Plus, View } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import StatusChip from '@/components/StatusChip.vue'
import EmptyState from '@/components/EmptyState.vue'
import { clientApi } from '@/api/client'
import { tunnelApi } from '@/api/tunnel'
import type { FrpClient, Tunnel } from '@/types'
import { copyText, formatTime, relativeTime } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const clientId = Number(route.params.id)

const loading = ref(true)
const client = ref<FrpClient | null>(null)
const tunnels = ref<Tunnel[]>([])

const tokenLoading = ref(false)
const command = ref('')
const tokenExpiresAt = ref<number | null>(null)

const configVisible = ref(false)
const configContent = ref('')

const enabledTunnelCount = computed(
  () => tunnels.value.filter((tunnel) => tunnel.status === 'ENABLED').length
)

const agentTokenLoading = ref(false)
const agentDisabling = ref(false)
const agentDialogVisible = ref(false)
const agentCommand = ref('')
const agentWindowsCommand = ref('')

async function load() {
  loading.value = true
  try {
    const [clientData, tunnelList] = await Promise.all([
      clientApi.get(clientId),
      tunnelApi.list({ clientId })
    ])
    client.value = clientData
    tunnels.value = tunnelList
  } finally {
    loading.value = false
  }
}

async function generateToken() {
  if (!client.value) return
  tokenLoading.value = true
  try {
    const result = await clientApi.createInstallToken(client.value.id)
    command.value = result.command
    tokenExpiresAt.value = result.expiresAt
    if (enabledTunnelCount.value === 0) {
      ElMessage.warning('安装命令已生成，但当前没有启用中的隧道')
    } else {
      ElMessage.success('安装命令已生成')
    }
  } finally {
    tokenLoading.value = false
  }
}

async function generateAgentToken() {
  if (!client.value) return
  agentTokenLoading.value = true
  try {
    const result = await clientApi.createAgentToken(client.value.id)
    agentCommand.value = result.command
    agentWindowsCommand.value = result.windowsCommand
    agentDialogVisible.value = true
    ElMessage.success('Agent 安装命令已生成')
    await load()
  } finally {
    agentTokenLoading.value = false
  }
}

async function disableAgent() {
  if (!client.value) return
  try {
    await ElMessageBox.confirm(
      '停用 Agent 后不再自动下发配置，已运行的 frpc 不会断开。确定继续吗？',
      '停用 Agent',
      { type: 'warning' }
    )
  } catch {
    return
  }
  agentDisabling.value = true
  try {
    await clientApi.disableAgent(client.value.id)
    ElMessage.success('Agent 已停用')
    await load()
  } finally {
    agentDisabling.value = false
  }
}

async function previewConfig() {
  if (!client.value) return
  const result = await clientApi.config(client.value.id)
  configContent.value = result.content
  configVisible.value = true
}

async function downloadConfig() {
  if (!client.value) return
  await clientApi.downloadConfig(client.value.id)
  if (enabledTunnelCount.value === 0) {
    ElMessage.warning('配置已下载，但当前没有启用中的隧道，运行时不会转发服务')
  } else {
    ElMessage.success('配置已开始下载')
  }
}

async function removeClient() {
  if (!client.value) return
  try {
    await ElMessageBox.confirm(
      `确定删除客户端 ${client.value.name} 吗？有隧道时无法删除。`,
      '删除客户端',
      { type: 'warning', confirmButtonText: '删除', confirmButtonClass: 'el-button--danger' }
    )
  } catch {
    return
  }
  await clientApi.remove(client.value.id)
  ElMessage.success('客户端已删除')
  await router.push('/clients')
}

async function copy(value: string) {
  if (!value) return
  await copyText(value)
  ElMessage.success('已复制')
}

onMounted(() => {
  if (!Number.isFinite(clientId)) {
    router.replace('/clients')
    return
  }
  load()
})
</script>

<style scoped>
.client-meta {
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

.card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.install-block {
  margin-bottom: 8px;
}

.no-tunnel-alert {
  margin: 12px 0;
}

.agent-command-block {
  margin-top: 14px;
}

.command-pre {
  margin: 8px 0;
  padding: 14px 16px;
  border-radius: var(--m3-radius-md);
  background: var(--m3-surface-container);
  font-family: "JetBrains Mono", "SFMono-Regular", Consolas, monospace;
  font-size: 12px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-all;
}

.config-actions {
  margin-top: 16px;
}

.binary-hint {
  margin-top: 10px;
  line-height: 1.6;
}

.agent-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

.agent-item {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 14px;
  border-radius: var(--m3-radius-lg);
  background: var(--m3-surface-container-low);
}

.agent-hint {
  margin: 0;
  line-height: 1.7;
}

.tunnel-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.tunnel-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px;
  border-radius: 14px;
  text-decoration: none;
  color: var(--m3-on-surface);
  transition: background-color 0.15s ease;
}

.tunnel-row:hover {
  background: var(--m3-surface-container);
}

.tunnel-main {
  flex: 1;
  min-width: 0;
}

.tunnel-name {
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 8px;
}

.type-tag {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--m3-tertiary-container);
  color: var(--m3-on-tertiary-container);
}

@media (max-width: 900px) {
  .client-meta {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 720px) {
  .client-meta {
    gap: 12px;
  }

  .agent-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
  }

  .agent-item {
    padding: 12px;
  }

  .agent-command-block .command-pre {
    font-size: 11px;
    padding: 12px;
  }
}

@media (max-width: 480px) {
  .agent-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
