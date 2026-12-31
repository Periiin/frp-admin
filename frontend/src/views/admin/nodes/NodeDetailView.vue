<template>
  <div v-loading="loading" class="page-stack">
    <PageHeader
      :title="node?.name || '节点详情'"
      :subtitle="node ? `${node.serverAddr}:${node.bindPort}` : ''"
    >
      <el-button :icon="ArrowLeft" @click="router.push('/admin/nodes')">返回</el-button>
      <el-button :icon="Connection" :loading="testing" @click="testNode">测试连接</el-button>
      <el-button :icon="Refresh" :loading="rotating" @click="rotateToken">轮换 Token</el-button>
    </PageHeader>

    <section v-if="node" class="m3-card">
      <div class="node-meta">
        <div class="meta-item">
          <span class="m3-label text-dim">状态</span>
          <StatusChip :status="node.status" />
        </div>
        <div class="meta-item">
          <span class="m3-label text-dim">版本</span>
          <span class="mono">{{ node.version || '—' }}</span>
        </div>
        <div class="meta-item">
          <span class="m3-label text-dim">Token</span>
          <span class="mono">{{ node.tokenMasked }}</span>
        </div>
        <div class="meta-item">
          <span class="m3-label text-dim">最近检查</span>
          <span>{{ formatTime(node.lastCheckedAt) }}</span>
        </div>
        <div class="meta-item">
          <span class="m3-label text-dim">已用端口</span>
          <span>{{ usedPorts.length }}</span>
        </div>
      </div>
    </section>

    <section class="m3-card">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="基本设置" name="settings">
          <el-form
            ref="settingsFormRef"
            :model="settingsForm"
            :rules="settingsRules"
            label-position="top"
            class="settings-form"
          >
            <el-form-item label="节点名称" prop="name">
              <el-input v-model="settingsForm.name" />
            </el-form-item>
            <div class="form-grid">
              <el-form-item label="服务器地址" prop="serverAddr">
                <el-input v-model="settingsForm.serverAddr" />
              </el-form-item>
              <el-form-item label="bindPort" prop="bindPort">
                <el-input-number v-model="settingsForm.bindPort" :min="1" :max="65535" controls-position="right" style="width: 100%" />
              </el-form-item>
            </div>
            <div class="form-grid">
              <el-form-item label="admin 地址" prop="adminAddr">
                <el-input v-model="settingsForm.adminAddr" />
              </el-form-item>
              <el-form-item label="adminPort" prop="adminPort">
                <el-input-number v-model="settingsForm.adminPort" :min="1" :max="65535" controls-position="right" style="width: 100%" />
              </el-form-item>
            </div>
            <div class="form-grid">
              <el-form-item label="vhostHTTPPort" prop="vhostHttpPort">
                <el-input-number v-model="settingsForm.vhostHttpPort" :min="1" :max="65535" controls-position="right" style="width: 100%" />
              </el-form-item>
              <el-form-item label="子域名后缀" prop="subdomainHost">
                <el-input v-model="settingsForm.subdomainHost" />
              </el-form-item>
            </div>
            <el-form-item label="配置下发">
              <el-switch
                v-model="settingsForm.applyEnabled"
                active-text="平台自动写入并重启"
                inactive-text="仅生成配置手动部署"
              />
              <div class="m3-label text-dim form-hint">
                仅本机节点可开启自动下发；远程节点请关闭并手动部署 frps.toml。
              </div>
            </el-form-item>
            <el-button type="primary" :loading="savingSettings" @click="saveSettings">保存设置</el-button>
          </el-form>
        </el-tab-pane>

        <el-tab-pane label="端口池" name="pools">
          <div class="tab-toolbar">
            <div>
              <div class="m3-title">端口池</div>
              <div class="m3-label text-muted">敏感端口会自动从 allowPorts 中剔除，不会分配给隧道</div>
            </div>
            <el-button type="primary" :icon="Plus" @click="openCreatePool">新增端口池</el-button>
          </div>

          <el-table :data="pools">
            <el-table-column label="端口区间" width="220">
              <template #default="{ row }">
                <span class="mono nowrap">{{ row.startPort }} - {{ row.endPort }}</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="130">
              <template #default="{ row }">
                <StatusChip :status="row.enabled ? 'ACTIVE' : 'DISABLED'" />
              </template>
            </el-table-column>
            <el-table-column label="备注" min-width="240">
              <template #default="{ row }">{{ row.remark || '—' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="130" fixed="right">
              <template #default="{ row }">
                <div class="table-actions">
                  <el-button text size="small" @click="openEditPool(row)">编辑</el-button>
                  <el-button text size="small" type="danger" @click="removePool(row)">删除</el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="配置预览与下发" name="config">
          <div class="tab-toolbar">
            <div>
              <div class="m3-title">frps.toml</div>
              <div class="m3-label text-muted">平台是配置文件唯一来源，应用前会执行 frps verify</div>
            </div>
            <div class="toolbar">
              <el-button :icon="Refresh" :loading="previewLoading" @click="loadPreview">刷新</el-button>
              <el-button
                v-if="node && !node.applyEnabled"
                :icon="Document"
                :loading="deployLoading"
                @click="loadDeployScript"
              >
                部署脚本
              </el-button>
              <el-button
                type="primary"
                :disabled="!previewContent || !node?.applyEnabled"
                @click="applyVisible = true"
              >
                应用配置
              </el-button>
            </div>
          </div>

          <el-alert
            v-if="node && !node.applyEnabled"
            type="info"
            :closable="false"
            title="该节点为手动配置模式：平台不会写入或重启本机 frps，请复制下方配置到该节点部署；自定义域名证书的反代目标为该节点的 serverAddr:vhostHTTPPort。"
            class="preview-alert"
          />
          <el-alert
            v-if="previewError"
            type="warning"
            :closable="false"
            :title="previewError"
            class="preview-alert"
          />
          <pre class="config-pre">{{ previewContent || '点击「刷新」生成配置预览' }}</pre>

          <div class="history-head">
            <div class="m3-title">配置历史</div>
            <span class="m3-label text-dim">最近 20 次</span>
          </div>
          <el-table :data="history">
            <el-table-column label="时间" width="190">
              <template #default="{ row }">
                <span class="nowrap">{{ formatTime(row.createdAt) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="变更说明" min-width="240">
              <template #default="{ row }">{{ row.reason || '—' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="110">
              <template #default="{ row }">
                <div class="table-actions">
                  <el-button text size="small" @click="viewHistory(row)">查看</el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </section>

    <el-dialog v-model="poolDialogVisible" :title="poolEditing ? '编辑端口池' : '新增端口池'" width="460px">
      <el-form ref="poolFormRef" :model="poolForm" :rules="poolRules" label-position="top">
        <div class="form-grid">
          <el-form-item label="起始端口" prop="startPort">
            <el-input-number v-model="poolForm.startPort" :min="1" :max="65535" controls-position="right" style="width: 100%" />
          </el-form-item>
          <el-form-item label="结束端口" prop="endPort">
            <el-input-number v-model="poolForm.endPort" :min="1" :max="65535" controls-position="right" style="width: 100%" />
          </el-form-item>
        </div>
        <el-form-item label="启用">
          <el-switch v-model="poolForm.enabled" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="poolForm.remark" placeholder="可选" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="poolDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="poolSaving" @click="savePool">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="applyVisible" title="应用 frps 配置" width="500px">
      <el-alert
        type="warning"
        :closable="false"
        title="应用会重启 frps，所有隧道会短暂断开并自动重连。"
      />
      <el-form label-position="top" class="apply-form">
        <el-form-item label="变更说明">
          <el-input
            v-model="applyReason"
            type="textarea"
            :rows="3"
            placeholder="如：新增端口池 10000-19999"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="applyVisible = false">取消</el-button>
        <el-button type="primary" :loading="applying" @click="applyConfig">校验并应用</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="tokenVisible" title="新的 frps Token" width="520px">
      <p class="m3-body text-muted">请更新所有客户端配置，旧 token 会立即失效。</p>
      <div class="token-box mono">{{ newToken }}</div>
      <template #footer>
        <el-button @click="tokenVisible = false">关闭</el-button>
        <el-button type="primary" @click="copy(newToken)">复制</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="historyVisible" :title="historyTitle" width="720px">
      <pre class="config-pre">{{ historyContent }}</pre>
    </el-dialog>

    <el-dialog v-model="deployVisible" title="手动部署命令" width="760px">
      <div class="deploy-meta m3-label text-muted">
        <div>服务名：<span class="mono">{{ deployService }}</span></div>
        <div>配置文件：<span class="mono">{{ deployConfigPath }}</span></div>
        <div>日志：<span class="mono">{{ deployLogPath }}</span></div>
      </div>
      <el-alert
        type="info"
        :closable="false"
        title="以 root 执行下面脚本会新增该节点自己的 frps 配置和 systemd 服务，不会改动已有的 frps.service。"
        class="deploy-alert"
      />
      <pre class="config-pre deploy-pre">{{ deployContent }}</pre>
      <template #footer>
        <el-button @click="deployVisible = false">关闭</el-button>
        <el-button type="primary" @click="copy(deployContent)">复制脚本</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { ArrowLeft, Connection, Document, Plus, Refresh } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import StatusChip from '@/components/StatusChip.vue'
import { nodeApi, type NodePayload } from '@/api/node'
import { portPoolApi, type PortPoolPayload } from '@/api/portPool'
import type { ConfigHistory, Node, PortPool } from '@/types'
import { copyText, formatTime } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const nodeId = Number(route.params.id)

const loading = ref(true)
const node = ref<Node | null>(null)
const pools = ref<PortPool[]>([])
const usedPorts = ref<number[]>([])
const history = ref<ConfigHistory[]>([])
const activeTab = ref('settings')

const settingsFormRef = ref<FormInstance>()
const settingsForm = reactive<NodePayload>(emptyNodeForm())
const savingSettings = ref(false)

const poolDialogVisible = ref(false)
const poolEditing = ref<PortPool | null>(null)
const poolFormRef = ref<FormInstance>()
const poolForm = reactive<PortPoolPayload>({
  startPort: 10000,
  endPort: 19999,
  enabled: true,
  remark: ''
})
const poolSaving = ref(false)

const previewContent = ref('')
const previewLoading = ref(false)
const previewError = ref('')

const applyVisible = ref(false)
const applyReason = ref('')
const applying = ref(false)

const testing = ref(false)
const rotating = ref(false)
const tokenVisible = ref(false)
const newToken = ref('')

const historyVisible = ref(false)
const historyContent = ref('')
const historyTitle = ref('配置版本')

const deployVisible = ref(false)
const deployLoading = ref(false)
const deployContent = ref('')
const deployService = ref('')
const deployConfigPath = ref('')
const deployLogPath = ref('')

const settingsRules: FormRules = {
  name: [{ required: true, message: '请输入节点名称', trigger: 'blur' }],
  serverAddr: [{ required: true, message: '请输入服务器地址', trigger: 'blur' }],
  bindPort: [{ required: true, message: '请输入 bindPort', trigger: 'change' }],
  adminAddr: [{ required: true, message: '请输入 admin 地址', trigger: 'blur' }],
  adminPort: [{ required: true, message: '请输入 adminPort', trigger: 'change' }],
  vhostHttpPort: [{ required: true, message: '请输入 vhostHTTPPort', trigger: 'change' }],
  subdomainHost: [{ required: true, message: '请输入子域名后缀', trigger: 'blur' }]
}

const poolRules: FormRules = {
  startPort: [{ required: true, message: '请输入起始端口', trigger: 'change' }],
  endPort: [{ required: true, message: '请输入结束端口', trigger: 'change' }]
}

function emptyNodeForm(): NodePayload {
  return {
    name: '',
    serverAddr: '',
    bindPort: 7000,
    adminAddr: '127.0.0.1',
    adminPort: 7500,
    vhostHttpPort: 8081,
    subdomainHost: '',
    applyEnabled: false
  }
}

async function loadNode() {
  const data = await nodeApi.get(nodeId)
  node.value = data
  Object.assign(settingsForm, {
    name: data.name,
    serverAddr: data.serverAddr,
    bindPort: data.bindPort,
    adminAddr: data.adminAddr,
    adminPort: data.adminPort,
    vhostHttpPort: data.vhostHttpPort,
    subdomainHost: data.subdomainHost,
    applyEnabled: data.applyEnabled
  })
}

async function loadPools() {
  const usage = await portPoolApi.usage(nodeId)
  pools.value = usage.pools
  usedPorts.value = usage.usedPorts
}

async function loadHistory() {
  history.value = await nodeApi.history(nodeId)
}

async function loadAll() {
  loading.value = true
  try {
    await Promise.all([loadNode(), loadPools(), loadHistory()])
  } finally {
    loading.value = false
  }
}

async function saveSettings() {
  if (!settingsFormRef.value) return
  const valid = await settingsFormRef.value.validate().catch(() => false)
  if (!valid) return

  savingSettings.value = true
  try {
    await nodeApi.update(nodeId, {
      ...settingsForm,
      name: settingsForm.name.trim(),
      serverAddr: settingsForm.serverAddr.trim(),
      adminAddr: settingsForm.adminAddr.trim(),
      subdomainHost: settingsForm.subdomainHost.trim().toLowerCase()
    })
    ElMessage.success('节点设置已更新')
    await loadNode()
  } finally {
    savingSettings.value = false
  }
}

function openCreatePool() {
  poolEditing.value = null
  Object.assign(poolForm, {
    startPort: 10000,
    endPort: 19999,
    enabled: true,
    remark: ''
  })
  poolDialogVisible.value = true
  nextTick(() => poolFormRef.value?.clearValidate())
}

function openEditPool(pool: PortPool) {
  poolEditing.value = pool
  Object.assign(poolForm, {
    startPort: pool.startPort,
    endPort: pool.endPort,
    enabled: pool.enabled === 1,
    remark: pool.remark ?? ''
  })
  poolDialogVisible.value = true
  nextTick(() => poolFormRef.value?.clearValidate())
}

async function savePool() {
  if (!poolFormRef.value) return
  const valid = await poolFormRef.value.validate().catch(() => false)
  if (!valid) return
  if (poolForm.startPort > poolForm.endPort) {
    ElMessage.warning('起始端口不能大于结束端口')
    return
  }

  poolSaving.value = true
  try {
    const payload: PortPoolPayload = {
      startPort: poolForm.startPort,
      endPort: poolForm.endPort,
      enabled: poolForm.enabled,
      remark: poolForm.remark ?? ''
    }
    if (poolEditing.value) {
      await portPoolApi.update(poolEditing.value.id, payload)
      ElMessage.success('端口池已更新')
    } else {
      await portPoolApi.create(nodeId, payload)
      ElMessage.success('端口池已创建')
    }
    poolDialogVisible.value = false
    previewContent.value = ''
    previewError.value = ''
    await loadPools()
  } finally {
    poolSaving.value = false
  }
}

async function removePool(pool: PortPool) {
  try {
    await ElMessageBox.confirm(
      `确定删除端口池 ${pool.startPort}-${pool.endPort} 吗？`,
      '删除端口池',
      { type: 'warning', confirmButtonText: '删除', confirmButtonClass: 'el-button--danger' }
    )
  } catch {
    return
  }
  await portPoolApi.remove(pool.id)
  ElMessage.success('端口池已删除')
  previewContent.value = ''
  previewError.value = ''
  await loadPools()
}

async function loadPreview() {
  previewLoading.value = true
  previewError.value = ''
  try {
    const result = await nodeApi.preview(nodeId)
    previewContent.value = result.content
  } catch (error) {
    previewContent.value = ''
    previewError.value = (error as Error).message
  } finally {
    previewLoading.value = false
  }
}

async function loadDeployScript() {
  deployLoading.value = true
  try {
    const result = await nodeApi.deployScript(nodeId)
    deployService.value = result.serviceName
    deployConfigPath.value = result.configPath
    deployLogPath.value = result.logPath
    deployContent.value = result.content
    deployVisible.value = true
  } finally {
    deployLoading.value = false
  }
}

async function applyConfig() {
  applying.value = true
  try {
    const result = await nodeApi.apply(nodeId, applyReason.value)
    ElMessage.success(`配置已应用，耗时 ${result.durationMs}ms`)
    applyVisible.value = false
    applyReason.value = ''
    await Promise.all([loadNode(), loadHistory(), loadPreview()])
  } catch {
    // 错误提示由 request 拦截器处理
  } finally {
    applying.value = false
  }
}

async function testNode() {
  testing.value = true
  try {
    const result = await nodeApi.test(nodeId)
    if (result.ok) {
      ElMessage.success(`连接成功，版本 ${result.version || '未知'}，${result.latencyMs}ms`)
    } else {
      ElMessage.warning(result.message)
    }
    await loadNode()
  } finally {
    testing.value = false
  }
}

async function rotateToken() {
  try {
    await ElMessageBox.confirm(
      '轮换后所有客户端都需要更新配置，确定继续吗？',
      '轮换 Token',
      { type: 'warning' }
    )
  } catch {
    return
  }
  rotating.value = true
  try {
    const result = await nodeApi.rotateToken(nodeId)
    newToken.value = result.token
    tokenVisible.value = true
    await loadNode()
  } finally {
    rotating.value = false
  }
}

function viewHistory(item: ConfigHistory) {
  historyContent.value = item.content
  historyTitle.value = item.reason || '配置版本'
  historyVisible.value = true
}

async function copy(value: string) {
  await copyText(value)
  ElMessage.success('已复制')
}

watch(activeTab, (tab) => {
  if (tab === 'config' && !previewContent.value && !previewLoading.value) {
    loadPreview()
  }
})

onMounted(() => {
  if (!Number.isFinite(nodeId)) {
    router.replace('/admin/nodes')
    return
  }
  loadAll()
})
</script>

<style scoped>
.node-meta {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 16px;
}

.meta-item {
  display: flex;
  flex-direction: column;
  gap: 8px;
  align-items: flex-start;
}

.settings-form {
  max-width: 760px;
  padding-top: 8px;
}

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
}

.form-hint {
  margin-top: 6px;
  line-height: 1.5;
}

.tab-toolbar {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}

.preview-alert {
  margin-bottom: 12px;
}

.history-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin: 28px 0 12px;
}

.apply-form {
  margin-top: 16px;
}

.token-box {
  margin-top: 16px;
  padding: 16px;
  border-radius: var(--m3-radius-lg);
  background: var(--m3-surface-container);
  word-break: break-all;
  font-size: 13px;
}

.deploy-meta {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 10px;
  line-height: 1.5;
}

.deploy-alert {
  margin-bottom: 12px;
}

.deploy-pre {
  max-height: 58vh;
}

@media (max-width: 900px) {
  .node-meta {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 560px) {
  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
