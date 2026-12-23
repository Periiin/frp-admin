<template>
  <div class="page-stack">
    <PageHeader title="客户端" subtitle="一台机器对应一份 frpc 配置">
      <el-button :icon="Refresh" @click="load">刷新</el-button>
      <el-button type="primary" :icon="Plus" @click="openCreate">新建客户端</el-button>
    </PageHeader>

    <section class="m3-card">
      <div class="toolbar table-toolbar">
        <el-input
          v-model="keyword"
          placeholder="搜索客户端名称"
          clearable
          style="max-width: 280px"
          @keyup.enter="load"
          @clear="load"
        >
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-button @click="load">搜索</el-button>
        <div class="spacer"></div>
        <span class="m3-label text-dim">共 {{ clients.length }} 个客户端</span>
      </div>

      <div v-if="isMobile" v-loading="loading" class="mobile-list">
        <div v-for="row in clients" :key="row.id" class="mobile-item">
          <div class="mobile-item-head">
            <div class="mobile-item-title">
              {{ row.name }}
              <span v-if="row.agentEnabled" class="agent-badge">Agent</span>
            </div>
            <StatusChip :status="row.status" />
          </div>
          <div class="mobile-item-meta">
            <span>{{ row.nodeName || '未绑定节点' }}</span>
            <span v-if="row.username">归属 {{ row.username }}</span>
          </div>
          <div class="mobile-item-meta">
            <span>隧道 {{ row.tunnelCount }} 条 · 在线 {{ row.onlineTunnelCount }}</span>
            <span>最近活跃 {{ relativeTime(row.lastSeenAt) }}</span>
          </div>
          <div class="mobile-item-foot">
            <span class="m3-label text-dim">创建 {{ formatTime(row.createdAt) }}</span>
            <div class="mobile-item-actions">
              <el-button size="small" @click="router.push(`/clients/${row.id}`)">详情</el-button>
              <el-button size="small" @click="openRename(row)">重命名</el-button>
              <el-button size="small" type="danger" plain @click="remove(row)">删除</el-button>
            </div>
          </div>
        </div>
      </div>

      <el-table v-else v-loading="loading" :data="clients">
        <el-table-column label="客户端" min-width="220">
          <template #default="{ row }">
            <div class="client-name">{{ row.name }}</div>
            <div class="m3-label text-dim">
              {{ row.nodeName || '未绑定节点' }}<template v-if="row.username"> · {{ row.username }}</template>
              <span v-if="row.agentEnabled" class="agent-badge">Agent</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="106">
          <template #default="{ row }">
            <StatusChip :status="row.status" />
          </template>
        </el-table-column>
        <el-table-column label="隧道" width="150">
          <template #default="{ row }">
            <div class="nowrap">{{ row.tunnelCount }} 条</div>
            <div class="m3-label text-dim nowrap">在线 {{ row.onlineTunnelCount }}</div>
          </template>
        </el-table-column>
        <el-table-column label="最近活跃" min-width="170">
          <template #default="{ row }">
            <span class="nowrap">{{ relativeTime(row.lastSeenAt) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="190">
          <template #default="{ row }">
            <span class="nowrap">{{ formatTime(row.createdAt) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="195" fixed="right">
          <template #default="{ row }">
            <div class="table-actions">
              <el-button text size="small" @click="router.push(`/clients/${row.id}`)">详情</el-button>
              <el-button text size="small" @click="openRename(row)">重命名</el-button>
              <el-button text size="small" type="danger" @click="remove(row)">删除</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <EmptyState
        v-if="!loading && clients.length === 0"
        :icon="Monitor"
        title="还没有客户端"
        description="客户端代表一台机器，隧道会归属到客户端并生成一份 frpc.toml。"
      >
        <el-button type="primary" @click="openCreate">新建客户端</el-button>
      </EmptyState>
    </section>

    <el-dialog v-model="createVisible" title="新建客户端" width="480px">
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="客户端名称" prop="name">
          <el-input v-model="form.name" placeholder="如：家里 NAS" />
        </el-form-item>
        <el-form-item label="所属节点" prop="nodeId">
          <el-select v-model="form.nodeId" placeholder="选择 frps 节点" style="width: 100%">
            <el-option
              v-for="node in nodeOptions"
              :key="node.id"
              :label="`${node.name} · ${node.serverAddr}`"
              :value="node.id"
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
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">创建</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="renameVisible" title="重命名客户端" width="420px">
      <el-form label-position="top">
        <el-form-item label="客户端名称">
          <el-input v-model="renameName" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="renameVisible = false">取消</el-button>
        <el-button type="primary" :loading="renaming" @click="saveRename">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Monitor, Plus, Refresh, Search } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import StatusChip from '@/components/StatusChip.vue'
import EmptyState from '@/components/EmptyState.vue'
import { clientApi } from '@/api/client'
import { nodeApi } from '@/api/node'
import type { FrpClient, NodeOption } from '@/types'
import { formatTime, relativeTime } from '@/utils/format'
import { useDevice } from '@/utils/device'

const router = useRouter()
const { isMobile } = useDevice()

const clients = ref<FrpClient[]>([])
const nodeOptions = ref<NodeOption[]>([])
const loading = ref(false)
const keyword = ref('')

const createVisible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const form = reactive<{ name: string; nodeId?: number }>({ name: '', nodeId: undefined })

const renameVisible = ref(false)
const renaming = ref(false)
const renameTarget = ref<FrpClient | null>(null)
const renameName = ref('')

const rules: FormRules = {
  name: [{ required: true, message: '请输入客户端名称', trigger: 'blur' }],
  nodeId: [{ required: true, message: '请选择节点', trigger: 'change' }]
}

async function load() {
  loading.value = true
  try {
    clients.value = await clientApi.list(keyword.value || undefined)
  } finally {
    loading.value = false
  }
}

async function loadNodes() {
  nodeOptions.value = await nodeApi.options()
}

function openCreate() {
  form.name = ''
  form.nodeId = nodeOptions.value.length === 1 ? nodeOptions.value[0].id : undefined
  createVisible.value = true
  nextTick(() => formRef.value?.clearValidate())
}

async function save() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    await clientApi.create({ name: form.name.trim(), nodeId: form.nodeId as number })
    ElMessage.success('客户端已创建')
    createVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

function openRename(client: FrpClient) {
  renameTarget.value = client
  renameName.value = client.name
  renameVisible.value = true
}

async function saveRename() {
  if (!renameTarget.value || !renameName.value.trim()) {
    ElMessage.warning('请输入客户端名称')
    return
  }
  renaming.value = true
  try {
    await clientApi.update(renameTarget.value.id, renameName.value.trim())
    ElMessage.success('客户端已重命名')
    renameVisible.value = false
    await load()
  } finally {
    renaming.value = false
  }
}

async function remove(client: FrpClient) {
  try {
    await ElMessageBox.confirm(
      `确定删除客户端 ${client.name} 吗？`,
      '删除客户端',
      { type: 'warning', confirmButtonText: '删除', confirmButtonClass: 'el-button--danger' }
    )
  } catch {
    return
  }
  await clientApi.remove(client.id)
  ElMessage.success('客户端已删除')
  await load()
}

onMounted(async () => {
  await Promise.all([load(), loadNodes()])
})
</script>

<style scoped>
.table-toolbar {
  margin-bottom: 16px;
}

.client-name {
  font-weight: 600;
}

.agent-badge {
  display: inline-flex;
  align-items: center;
  margin-left: 6px;
  padding: 1px 6px;
  border-radius: 999px;
  background: var(--m3-tertiary-container);
  color: var(--m3-on-tertiary-container);
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.3px;
}
</style>
