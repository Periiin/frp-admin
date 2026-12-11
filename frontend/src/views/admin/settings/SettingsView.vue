<template>
  <div class="page-stack">
    <PageHeader title="系统设置" subtitle="安全策略与客户端分发配置">
      <el-button :icon="Refresh" @click="load">刷新</el-button>
    </PageHeader>

    <section v-loading="loading" class="m3-card settings-card">
      <el-form label-position="top">
        <el-form-item label="敏感端口">
          <el-input
            v-model="form.sensitivePorts"
            type="textarea"
            :rows="3"
            placeholder="22, 23, 135, 445, 3306..."
          />
          <div class="field-hint m3-label text-muted">
            这些端口不会出现在 frps 的 allowPorts 中，也不会分配给隧道。支持逗号或空格分隔。
          </div>
        </el-form-item>

        <el-form-item label="保留子域名">
          <el-input
            v-model="form.reservedSubdomains"
            type="textarea"
            :rows="2"
            placeholder="www, api, admin, mail..."
          />
          <div class="field-hint m3-label text-muted">
            这些子域名不允许用户申请，避免与平台或常见服务冲突。
          </div>
        </el-form-item>

        <div class="form-grid">
          <el-form-item label="安装 Token 有效期（秒）">
            <el-input-number
              v-model="form.installTokenTtl"
              :min="60"
              :max="86400"
              :step="60"
              controls-position="right"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="frpc 版本">
            <el-input v-model="form.frpcVersion" placeholder="0.63.0" />
          </el-form-item>
        </div>

        <el-form-item label="frpc 二进制下载地址">
          <el-input
            v-model="form.frpcDownloadBase"
            placeholder="https://.../frpc-{version}-{arch}"
          />
          <div class="field-hint m3-label text-muted">
            留空表示使用平台本地缓存目录。支持 {version} 和 {arch} 占位符。
          </div>
        </el-form-item>

        <div class="settings-actions">
          <el-button type="primary" :loading="saving" @click="save">保存设置</el-button>
        </div>
      </el-form>
    </section>

    <section class="m3-card">
      <div class="m3-title">部署提醒</div>
      <ul class="tips m3-body text-muted">
        <li>平台默认只监听 <span class="mono">127.0.0.1:8080</span>，由 Nginx 统一暴露 HTTPS。</li>
        <li>frps 的 dashboard / admin API 应只监听 <span class="mono">127.0.0.1</span>。</li>
        <li>生产环境务必通过环境变量覆盖 <span class="mono">APP_SECRET_KEY</span> 与初始管理员密码。</li>
        <li>应用 frps 配置需要 <span class="mono">FRP_APPLY_ENABLED=true</span> 和受限 sudoers 权限。</li>
      </ul>
    </section>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import { settingsApi } from '@/api/settings'

const loading = ref(false)
const saving = ref(false)

const form = reactive({
  sensitivePorts: '',
  reservedSubdomains: '',
  installTokenTtl: 600,
  frpcVersion: '',
  frpcDownloadBase: ''
})

async function load() {
  loading.value = true
  try {
    const [settings, ports] = await Promise.all([
      settingsApi.get(),
      settingsApi.sensitivePorts()
    ])
    form.sensitivePorts = ports.ports.join(', ')
    form.reservedSubdomains = settings.reserved_subdomains ?? ''
    form.installTokenTtl = Number(settings.install_token_ttl_seconds || 600)
    form.frpcVersion = settings.frpc_version ?? ''
    form.frpcDownloadBase = settings.frpc_download_base ?? ''
  } finally {
    loading.value = false
  }
}

function parsePorts(): number[] {
  return form.sensitivePorts
    .split(/[,\s]+/)
    .map((item) => item.trim())
    .filter(Boolean)
    .map(Number)
    .filter((port) => Number.isInteger(port) && port >= 1 && port <= 65535)
}

async function save() {
  const ports = parsePorts()
  if (ports.length === 0) {
    ElMessage.warning('请至少保留一个敏感端口')
    return
  }
  saving.value = true
  try {
    await Promise.all([
      settingsApi.update({
        reserved_subdomains: form.reservedSubdomains.trim(),
        install_token_ttl_seconds: String(form.installTokenTtl),
        frpc_version: form.frpcVersion.trim(),
        frpc_download_base: form.frpcDownloadBase.trim()
      }),
      settingsApi.updateSensitivePorts(ports)
    ])
    ElMessage.success('设置已保存')
    await load()
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.settings-card {
  max-width: 880px;
}

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
}

.field-hint {
  margin-top: 6px;
  line-height: 1.5;
}

.settings-actions {
  margin-top: 8px;
}

.tips {
  margin: 12px 0 0;
  padding-left: 20px;
  line-height: 1.9;
}

.tips .mono {
  font-size: 12px;
  color: var(--m3-on-surface);
}

@media (max-width: 560px) {
  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
