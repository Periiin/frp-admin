<template>
  <div class="page-stack">
    <PageHeader title="新建隧道" subtitle="四步完成，配置会自动写入客户端的 frpc.toml">
      <el-button :icon="ArrowLeft" @click="router.push('/tunnels')">返回</el-button>
    </PageHeader>

    <section class="m3-card wizard-card">
      <el-steps :active="step" finish-status="success" align-center class="wizard-steps">
        <el-step title="类型" />
        <el-step title="客户端与本地服务" />
        <el-step title="公网入口" />
        <el-step title="高级选项" />
      </el-steps>

      <div v-if="created" class="success-panel">
        <div class="success-icon">
          <el-icon><CircleCheck /></el-icon>
        </div>
        <h2 class="m3-headline">隧道已创建</h2>
        <p class="m3-body text-muted">
          {{ created.name }} · <span class="mono">{{ created.accessAddress }}</span>
        </p>
        <div class="toolbar success-actions">
          <el-button @click="resetWizard">继续创建</el-button>
          <el-button type="primary" @click="router.push(`/tunnels/${created.id}`)">查看隧道</el-button>
        </div>
      </div>

      <div v-else class="wizard-body">
        <div v-if="step === 0" class="type-grid">
          <button class="type-card" :class="{ selected: form.type === 'TCP' }" @click="form.type = 'TCP'">
            <el-icon class="type-icon"><Connection /></el-icon>
            <div class="m3-title">TCP 隧道</div>
            <div class="m3-label text-muted">
              通过公网端口访问内网 TCP 服务，如 SSH、数据库、RDP。
            </div>
            <div class="type-meta">远程端口自动分配</div>
          </button>

          <button class="type-card" :class="{ selected: form.type === 'HTTP' }" @click="form.type = 'HTTP'">
            <el-icon class="type-icon"><Link /></el-icon>
            <div class="m3-title">HTTP 隧道</div>
            <div class="m3-label text-muted">
              通过泛域名访问 Web 服务，自动获得 HTTPS。
            </div>
            <div class="type-meta">子域名自动生成</div>
          </button>
        </div>

        <div v-else-if="step === 1" class="form-section">
          <div class="field-grid">
            <div class="field">
              <label class="field-label">客户端 <span class="req">*</span></label>
              <div class="client-select-row">
                <el-select v-model="form.clientId" placeholder="选择客户端" style="flex: 1">
                  <el-option
                    v-for="client in clients"
                    :key="client.id"
                    :label="`${client.name} · ${client.nodeName || '未绑定节点'}`"
                    :value="client.id"
                  />
                </el-select>
                <el-button :icon="Plus" @click="openClientDialog">新建</el-button>
              </div>
              <div v-if="selectedClient" class="field-hint m3-label text-dim">
                节点：{{ selectedClient.nodeName || '未绑定节点' }}
              </div>
            </div>

            <div class="field">
              <label class="field-label">隧道名称 <span class="req">*</span></label>
              <el-input v-model="form.name" placeholder="如：nas-ssh" />
              <div class="field-hint m3-label text-dim">用于生成代理名和默认子域名</div>
            </div>
          </div>

          <div class="field-grid">
            <div class="field">
              <label class="field-label">本地地址 <span class="req">*</span></label>
              <el-input v-model="form.localIp" placeholder="127.0.0.1" />
            </div>
            <div class="field">
              <label class="field-label">本地端口 <span class="req">*</span></label>
              <el-input-number
                v-model="form.localPort"
                :min="1"
                :max="65535"
                controls-position="right"
                style="width: 100%"
              />
            </div>
          </div>

          <el-alert
            v-if="clients.length === 0"
            type="info"
            :closable="false"
            title="还没有客户端。先创建一个客户端，代表运行服务的那台机器。"
          />
        </div>

        <div v-else-if="step === 2" class="form-section">
          <template v-if="form.type === 'TCP'">
            <div class="field-grid">
              <div class="field">
                <label class="field-label">远程端口</label>
                <div class="port-mode">
                  <el-switch v-model="form.autoPort" active-text="自动分配" />
                  <el-input-number
                    v-if="!form.autoPort"
                    v-model="form.remotePort"
                    :min="1"
                    :max="65535"
                    controls-position="right"
                    style="width: 100%"
                  />
                </div>
              </div>
              <div class="field">
                <label class="field-label">预计入口</label>
                <div class="preview-box mono">
                  {{ nextPort ? `${node?.serverAddr}:${nextPort}` : '端口池已用尽' }}
                </div>
              </div>
            </div>
            <div class="field-hint m3-label text-muted">
              {{ form.autoPort
                ? '创建时从端口池自动分配，敏感端口会被跳过。'
                : '手填端口必须在启用的端口池内，且未被占用。' }}
            </div>
          </template>

          <template v-else>
            <div class="field">
              <label class="field-label">子域名</label>
              <el-input v-model="form.subdomain" placeholder="留空自动生成，如 myblog">
                <template #append>.{{ node?.subdomainHost || 'frp.example.com' }}</template>
              </el-input>
            </div>
            <div class="subdomain-preview">
              <span class="m3-label text-dim">访问地址</span>
              <span class="mono">{{ entryPreview }}</span>
              <StatusChip
                v-if="subdomainCheck"
                :status="subdomainCheck.available ? 'ACTIVE' : 'DISABLED'"
                :text="subdomainCheck.message"
              />
              <el-button
                v-if="form.subdomain"
                text
                size="small"
                :loading="checkingSubdomain"
                @click="checkSubdomain"
              >
                检查可用性
              </el-button>
            </div>
            <div class="field-hint m3-label text-muted">
              HTTP 隧道依赖泛域名证书，确保 <span class="mono">*.{{ node?.subdomainHost || 'frp.example.com' }}</span>
              已解析并配置 HTTPS。
            </div>
          </template>
        </div>

        <div v-else class="form-section">
          <div class="field-grid">
            <div class="field">
              <label class="field-label">加密</label>
              <el-switch v-model="form.encryption" />
            </div>
            <div class="field">
              <label class="field-label">压缩</label>
              <el-switch v-model="form.compression" />
            </div>
          </div>

          <div class="field">
            <label class="field-label">带宽限制</label>
            <el-input v-model="form.bandwidthLimit" placeholder="如 2MB，留空继承用户默认带宽" />
          </div>

          <div class="field">
            <label class="field-label">备注</label>
            <el-input v-model="form.remark" type="textarea" :rows="2" placeholder="可选" />
          </div>

          <div class="summary-box">
            <div class="summary-row"><span>类型</span><span>{{ form.type }}</span></div>
            <div class="summary-row"><span>客户端</span><span>{{ selectedClient?.name || '—' }}</span></div>
            <div class="summary-row">
              <span>本地服务</span>
              <span class="mono">{{ form.localIp }}:{{ form.localPort }}</span>
            </div>
            <div class="summary-row">
              <span>公网入口</span>
              <span class="mono">{{ entryPreview }}</span>
            </div>
          </div>
        </div>

        <div class="wizard-actions">
          <el-button v-if="step > 0" @click="step--">上一步</el-button>
          <div class="spacer"></div>
          <el-button v-if="step < 3" type="primary" @click="next">下一步</el-button>
          <el-button v-else type="primary" :loading="creating" @click="create">创建隧道</el-button>
        </div>
      </div>
    </section>

    <el-dialog v-model="clientDialogVisible" title="新建客户端" width="460px">
      <el-form ref="clientFormRef" :model="clientForm" :rules="clientRules" label-position="top">
        <el-form-item label="客户端名称" prop="name">
          <el-input v-model="clientForm.name" placeholder="如：家里 NAS" />
        </el-form-item>
        <el-form-item label="所属节点" prop="nodeId">
          <el-select v-model="clientForm.nodeId" placeholder="选择 frps 节点" style="width: 100%">
            <el-option
              v-for="nodeItem in nodeOptions"
              :key="nodeItem.id"
              :label="`${nodeItem.name} · ${nodeItem.serverAddr}`"
              :value="nodeItem.id"
            />
          </el-select>
        </el-form-item>
        <el-alert
          v-if="nodeOptions.length === 0"
          type="warning"
          :closable="false"
          title="还没有可用节点，请联系管理员先添加 frps 节点。"
        />
      </el-form>
      <template #footer>
        <el-button @click="clientDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="clientSaving" @click="saveClient">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { ArrowLeft, CircleCheck, Connection, Link, Plus } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import StatusChip from '@/components/StatusChip.vue'
import { clientApi } from '@/api/client'
import { nodeApi } from '@/api/node'
import { tunnelApi } from '@/api/tunnel'
import type { FrpClient, NodeOption, SubdomainCheck, Tunnel, TunnelType } from '@/types'

const router = useRouter()
const route = useRoute()

const step = ref(0)
const form = reactive({
  type: 'TCP' as TunnelType,
  clientId: undefined as number | undefined,
  name: '',
  localIp: '127.0.0.1',
  localPort: 8080,
  autoPort: true,
  remotePort: undefined as number | undefined,
  subdomain: '',
  encryption: true,
  compression: false,
  bandwidthLimit: '',
  remark: ''
})

const clients = ref<FrpClient[]>([])
const nodeOptions = ref<NodeOption[]>([])
const nextPort = ref<number | null>(null)
const subdomainCheck = ref<SubdomainCheck | null>(null)
const checkingSubdomain = ref(false)
const creating = ref(false)
const created = ref<Tunnel | null>(null)

const clientDialogVisible = ref(false)
const clientSaving = ref(false)
const clientFormRef = ref<FormInstance>()
const clientForm = reactive<{ name: string; nodeId?: number }>({ name: '', nodeId: undefined })
const clientRules: FormRules = {
  name: [{ required: true, message: '请输入客户端名称', trigger: 'blur' }],
  nodeId: [{ required: true, message: '请选择节点', trigger: 'change' }]
}

const selectedClient = computed(() => clients.value.find((client) => client.id === form.clientId))
const node = computed(() => {
  const nodeId = selectedClient.value?.nodeId
  return nodeOptions.value.find((item) => item.id === nodeId)
})
const entryPreview = computed(() => {
  if (form.type === 'TCP') {
    const port = form.autoPort ? nextPort.value : form.remotePort
    return node.value ? `${node.value.serverAddr}:${port ?? '自动分配'}` : '—'
  }
  return form.subdomain
    ? `https://${form.subdomain}.${node.value?.subdomainHost || 'frp.example.com'}`
    : '创建时自动生成'
})

async function loadClients() {
  clients.value = await clientApi.list()
  const queryClientId = Number(route.query.clientId)
  if (Number.isFinite(queryClientId) && clients.value.some((client) => client.id === queryClientId)) {
    form.clientId = queryClientId
  }
}

async function loadNodes() {
  nodeOptions.value = await nodeApi.options()
  if (nodeOptions.value.length === 1) {
    clientForm.nodeId = nodeOptions.value[0].id
  }
}

async function loadNextPort() {
  if (!node.value) {
    nextPort.value = null
    return
  }
  const result = await tunnelApi.nextPort(node.value.id)
  nextPort.value = result.port
}

async function checkSubdomain() {
  const subdomain = form.subdomain.trim()
  if (!subdomain) {
    subdomainCheck.value = null
    return
  }
  if (!node.value) {
    ElMessage.warning('请先选择客户端')
    return
  }
  checkingSubdomain.value = true
  try {
    subdomainCheck.value = await tunnelApi.checkSubdomain(node.value.id, subdomain)
  } finally {
    checkingSubdomain.value = false
  }
}

function validateBasics(): boolean {
  if (!form.clientId) {
    ElMessage.warning('请选择客户端')
    return false
  }
  if (!form.name.trim()) {
    ElMessage.warning('请输入隧道名称')
    return false
  }
  if (!form.localIp.trim()) {
    ElMessage.warning('请输入本地地址')
    return false
  }
  if (!form.localPort) {
    ElMessage.warning('请输入本地端口')
    return false
  }
  return true
}

async function validateEntry(): Promise<boolean> {
  if (form.type === 'TCP') {
    if (form.autoPort && nextPort.value == null) {
      ElMessage.warning('端口池已用尽，请联系管理员扩容')
      return false
    }
    if (!form.autoPort && !form.remotePort) {
      ElMessage.warning('请输入远程端口')
      return false
    }
  } else {
    const subdomain = form.subdomain.trim()
    if (subdomain) {
      await checkSubdomain()
      if (!subdomainCheck.value?.available) {
        ElMessage.warning(subdomainCheck.value?.message || '子域名不可用')
        return false
      }
    }
  }
  return true
}

async function next() {
  if (step.value === 1 && !validateBasics()) {
    return
  }
  if (step.value === 2 && !(await validateEntry())) {
    return
  }
  step.value = Math.min(step.value + 1, 3)
  if (step.value === 2) {
    subdomainCheck.value = null
    if (form.type === 'TCP') {
      await loadNextPort()
    }
  }
}

async function create() {
  if (!validateBasics() || !(await validateEntry())) {
    return
  }
  creating.value = true
  try {
    const tunnel = await tunnelApi.create({
      clientId: form.clientId as number,
      name: form.name.trim(),
      type: form.type,
      localIp: form.localIp.trim(),
      localPort: form.localPort,
      remotePort: form.type === 'TCP'
        ? (form.autoPort ? null : (form.remotePort ?? null))
        : null,
      subdomain: form.type === 'HTTP' ? (form.subdomain.trim() || null) : null,
      encryption: form.encryption,
      compression: form.compression,
      bandwidthLimit: form.bandwidthLimit.trim() || null,
      remark: form.remark.trim() || null
    })
    created.value = tunnel
    ElMessage.success('隧道已创建')
  } finally {
    creating.value = false
  }
}

function resetWizard() {
  step.value = 0
  created.value = null
  form.type = 'TCP'
  form.clientId = undefined
  form.name = ''
  form.localIp = '127.0.0.1'
  form.localPort = 8080
  form.autoPort = true
  form.remotePort = undefined
  form.subdomain = ''
  form.encryption = true
  form.compression = false
  form.bandwidthLimit = ''
  form.remark = ''
  nextPort.value = null
  subdomainCheck.value = null
  loadClients()
}

function openClientDialog() {
  clientForm.name = ''
  clientForm.nodeId = nodeOptions.value.length === 1 ? nodeOptions.value[0].id : undefined
  clientDialogVisible.value = true
  nextTick(() => clientFormRef.value?.clearValidate())
}

async function saveClient() {
  if (!clientFormRef.value) return
  const valid = await clientFormRef.value.validate().catch(() => false)
  if (!valid) return
  clientSaving.value = true
  try {
    const client = await clientApi.create({
      name: clientForm.name.trim(),
      nodeId: clientForm.nodeId as number
    })
    clients.value.unshift(client)
    form.clientId = client.id
    clientDialogVisible.value = false
    ElMessage.success('客户端已创建')
  } finally {
    clientSaving.value = false
  }
}

onMounted(async () => {
  await Promise.all([loadClients(), loadNodes()])
})
</script>

<style scoped>
.wizard-card {
  padding: 32px;
}

.wizard-steps {
  margin-bottom: 36px;
}

.wizard-body {
  max-width: 880px;
  margin: 0 auto;
}

.type-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 20px;
}

.type-card {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
  padding: 24px;
  border-radius: 20px;
  border: 2px solid var(--m3-outline-variant);
  background: var(--m3-surface-container-lowest);
  color: var(--m3-on-surface);
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.15s ease, background-color 0.15s ease, transform 0.12s ease;
}

.type-card:hover {
  background: var(--m3-surface-container-low);
}

.type-card.selected {
  border-color: var(--m3-primary);
  background: color-mix(in srgb, var(--m3-primary-container) 35%, var(--m3-surface-container-lowest));
}

.type-icon {
  font-size: 32px;
  color: var(--m3-primary);
  margin-bottom: 4px;
}

.type-meta {
  margin-top: 8px;
  font-size: 12px;
  font-weight: 600;
  color: var(--m3-primary);
}

.form-section {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.field-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 20px;
}

.field {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
}

.field-label {
  font-size: 13px;
  font-weight: 500;
  color: var(--m3-on-surface-variant);
}

.req {
  color: var(--m3-error);
}

.field-hint {
  margin-top: 2px;
  line-height: 1.5;
}

.client-select-row {
  display: flex;
  gap: 8px;
}

.port-mode {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.preview-box {
  padding: 10px 14px;
  border-radius: var(--m3-radius-md);
  background: var(--m3-surface-container);
  font-size: 13px;
  min-height: 40px;
  display: flex;
  align-items: center;
}

.subdomain-preview {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  padding: 12px 14px;
  border-radius: var(--m3-radius-md);
  background: var(--m3-surface-container);
}

.summary-box {
  margin-top: 4px;
  padding: 16px 18px;
  border-radius: var(--m3-radius-lg);
  background: var(--m3-surface-container-low);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.summary-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  font-size: 14px;
}

.summary-row > span:first-child {
  color: var(--m3-on-surface-variant);
}

.wizard-actions {
  display: flex;
  align-items: center;
  margin-top: 32px;
}

.success-panel {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: 8px;
  padding: 48px 24px 32px;
}

.success-icon {
  width: 80px;
  height: 80px;
  border-radius: 28px;
  display: grid;
  place-items: center;
  font-size: 40px;
  background: var(--m3-success-container);
  color: var(--m3-on-success-container);
  margin-bottom: 8px;
}

.success-panel h2 {
  margin: 0;
}

.success-panel p {
  margin: 0;
}

.success-actions {
  margin-top: 20px;
  justify-content: center;
}

@media (max-width: 720px) {
  .wizard-card {
    padding: 16px;
  }

  .wizard-steps {
    margin-bottom: 20px;
  }

  .wizard-steps .el-step__title {
    font-size: 12px;
  }

  .type-grid,
  .field-grid {
    grid-template-columns: 1fr;
    gap: 12px;
  }

  .type-card {
    padding: 18px;
  }

  .wizard-actions {
    margin-top: 22px;
  }

  .summary-row {
    align-items: flex-start;
    gap: 10px;
  }

  .summary-row > span:last-child {
    text-align: right;
    word-break: break-all;
  }
}
</style>
