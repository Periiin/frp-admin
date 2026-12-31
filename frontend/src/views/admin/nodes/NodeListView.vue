<template>
  <div class="page-stack">
    <PageHeader title="节点管理" subtitle="frps 节点的接入、配置与状态">
      <el-button :icon="Refresh" @click="load">刷新</el-button>
      <el-button type="primary" :icon="Plus" @click="openCreate">新建节点</el-button>
    </PageHeader>

    <section class="m3-card">
      <el-table v-loading="loading" :data="nodes">
        <el-table-column label="节点" width="195">
          <template #default="{ row }">
            <div class="node-name" :title="row.name">{{ row.name }}</div>
            <div class="m3-label text-dim node-addr" :title="`${row.serverAddr}:${row.bindPort}`">
              {{ row.serverAddr }}:{{ row.bindPort }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="106">
          <template #default="{ row }">
            <StatusChip :status="row.status" />
          </template>
        </el-table-column>
        <el-table-column label="版本" width="88">
          <template #default="{ row }">
            <span class="mono m3-label nowrap">{{ row.version || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="运行入口" min-width="155">
          <template #default="{ row }">
            <div class="m3-label text-muted nowrap">vhost :{{ row.vhostHttpPort }}</div>
            <div class="m3-label text-dim entry-host" :title="`*.${row.subdomainHost}`">*.{{ row.subdomainHost }}</div>
          </template>
        </el-table-column>
        <el-table-column label="配置下发" width="88">
          <template #default="{ row }">
            <el-tag :type="row.applyEnabled ? 'success' : 'info'" effect="light" round>
              {{ row.applyEnabled ? '自动' : '手动' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="Token" width="115">
          <template #default="{ row }">
            <span class="mono m3-label nowrap">{{ row.tokenMasked }}</span>
          </template>
        </el-table-column>
        <el-table-column label="最近检查" width="158">
          <template #default="{ row }">
            <span class="nowrap">{{ formatTime(row.lastCheckedAt) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="166">
          <template #default="{ row }">
            <div class="table-actions">
              <el-button text size="small" @click="goDetail(row.id)">详情</el-button>
              <el-button text size="small" :loading="testingId === row.id" @click="test(row)">
                测试
              </el-button>
              <el-button text size="small" type="danger" @click="remove(row)">删除</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="dialogVisible" title="新建节点" width="560px">
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="节点名称" prop="name">
          <el-input v-model="form.name" placeholder="如：广州 01" />
        </el-form-item>
        <div class="form-grid">
          <el-form-item label="服务器地址" prop="serverAddr">
            <el-input v-model="form.serverAddr" placeholder="frp.example.com" />
          </el-form-item>
          <el-form-item label="bindPort" prop="bindPort">
            <el-input-number v-model="form.bindPort" :min="1" :max="65535" controls-position="right" style="width: 100%" />
          </el-form-item>
        </div>
        <div class="form-grid">
          <el-form-item label="admin 地址" prop="adminAddr">
            <el-input v-model="form.adminAddr" placeholder="127.0.0.1" />
          </el-form-item>
          <el-form-item label="adminPort" prop="adminPort">
            <el-input-number v-model="form.adminPort" :min="1" :max="65535" controls-position="right" style="width: 100%" />
          </el-form-item>
        </div>
        <div class="form-grid">
          <el-form-item label="vhostHTTPPort" prop="vhostHttpPort">
            <el-input-number v-model="form.vhostHttpPort" :min="1" :max="65535" controls-position="right" style="width: 100%" />
          </el-form-item>
          <el-form-item label="子域名后缀" prop="subdomainHost">
            <el-input v-model="form.subdomainHost" placeholder="frp.example.com" />
          </el-form-item>
        </div>
        <el-form-item label="配置下发">
          <el-switch
            v-model="form.applyEnabled"
            active-text="平台自动写入并重启"
            inactive-text="仅生成配置手动部署"
          />
          <div class="m3-label text-dim form-hint">
            仅本机部署的节点可开启自动下发；多节点时只能有一个节点开启，其他节点请手动部署 frps.toml。
          </div>
        </el-form-item>
        <el-alert
          type="info"
          :closable="false"
          title="创建时会自动校验本机端口及同机节点端口冲突；创建后自动生成 frps token 和 dashboard 密码，只显示一次。"
        />
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">创建</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="credentialVisible" title="节点凭据（仅显示一次）" width="560px">
      <p class="m3-body text-muted">
        请立即保存以下内容。frps token 将写入 frps 和所有 frpc 配置。
      </p>
      <div class="cred-row">
        <div class="m3-label text-muted">frps token</div>
        <div class="cred-value">
          <code class="mono">{{ createdToken }}</code>
          <el-button text size="small" @click="copy(createdToken)">复制</el-button>
        </div>
      </div>
      <div class="cred-row">
        <div class="m3-label text-muted">dashboard 密码</div>
        <div class="cred-value">
          <code class="mono">{{ createdAdminPassword }}</code>
          <el-button text size="small" @click="copy(createdAdminPassword)">复制</el-button>
        </div>
      </div>
      <el-alert
        class="cred-alert"
        type="warning"
        :closable="false"
        title="轮换 token 会使现有客户端配置失效，需要重新下发配置。"
      />
      <p class="m3-label text-dim deploy-tip">
        手动下发节点请到节点详情 →「配置预览与下发」→「部署脚本」获取部署命令。
      </p>
      <template #footer>
        <el-button type="primary" @click="credentialVisible = false">我已保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import StatusChip from '@/components/StatusChip.vue'
import { nodeApi, type NodePayload } from '@/api/node'
import type { Node } from '@/types'
import { copyText, formatTime } from '@/utils/format'

const router = useRouter()

const nodes = ref<Node[]>([])
const loading = ref(false)
const testingId = ref<number | null>(null)

const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const form = reactive<NodePayload>(emptyForm())

const credentialVisible = ref(false)
const createdToken = ref('')
const createdAdminPassword = ref('')

const rules: FormRules = {
  name: [{ required: true, message: '请输入节点名称', trigger: 'blur' }],
  serverAddr: [{ required: true, message: '请输入服务器地址', trigger: 'blur' }],
  bindPort: [{ required: true, message: '请输入 bindPort', trigger: 'change' }],
  adminAddr: [{ required: true, message: '请输入 admin 地址', trigger: 'blur' }],
  adminPort: [{ required: true, message: '请输入 adminPort', trigger: 'change' }],
  vhostHttpPort: [{ required: true, message: '请输入 vhostHTTPPort', trigger: 'change' }],
  subdomainHost: [{ required: true, message: '请输入子域名后缀', trigger: 'blur' }]
}

function emptyForm(): NodePayload {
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

async function load() {
  loading.value = true
  try {
    nodes.value = await nodeApi.list()
  } finally {
    loading.value = false
  }
}

function openCreate() {
  Object.assign(form, emptyForm(), {
    applyEnabled: !nodes.value.some((node) => node.applyEnabled)
  })
  dialogVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

async function save() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return

  saving.value = true
  try {
    const result = await nodeApi.create({
      ...form,
      name: form.name.trim(),
      serverAddr: form.serverAddr.trim(),
      adminAddr: form.adminAddr.trim(),
      subdomainHost: form.subdomainHost.trim().toLowerCase()
    })
    createdToken.value = result.token
    createdAdminPassword.value = result.adminPassword
    dialogVisible.value = false
    credentialVisible.value = true
    await load()
  } finally {
    saving.value = false
  }
}

async function test(node: Node) {
  testingId.value = node.id
  try {
    const result = await nodeApi.test(node.id)
    if (result.ok) {
      ElMessage.success(`连接成功，版本 ${result.version || '未知'}，${result.latencyMs}ms`)
    } else {
      ElMessage.warning(result.message)
    }
    await load()
  } finally {
    testingId.value = null
  }
}

async function remove(node: Node) {
  try {
    await ElMessageBox.confirm(
      `确定删除节点 ${node.name} 吗？节点下的端口池会一并删除。`,
      '删除节点',
      { type: 'warning', confirmButtonText: '删除', confirmButtonClass: 'el-button--danger' }
    )
  } catch {
    return
  }
  await nodeApi.remove(node.id)
  ElMessage.success('节点已删除')
  await load()
}

function goDetail(id: number) {
  router.push(`/admin/nodes/${id}`)
}

async function copy(value: string) {
  await copyText(value)
  ElMessage.success('已复制')
}

onMounted(load)
</script>

<style scoped>
.node-name {
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.node-addr,
.entry-host {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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

.cred-row {
  margin-top: 18px;
}

.cred-value {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 6px;
  padding: 12px 14px;
  border-radius: var(--m3-radius-md);
  background: var(--m3-surface-container);
}

.cred-value code {
  flex: 1;
  word-break: break-all;
  font-size: 13px;
}

.cred-alert {
  margin-top: 20px;
}

.deploy-tip {
  margin: 12px 0 0;
  line-height: 1.5;
}

@media (max-width: 560px) {
  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
