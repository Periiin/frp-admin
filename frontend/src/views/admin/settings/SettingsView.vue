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

    <section v-loading="alertLoading" class="m3-card settings-card">
      <div class="m3-title">告警通知</div>
      <p class="m3-label text-muted alert-desc">
        节点离线、隧道断开或单隧道今日流量超限时触发。保存后再发送测试通知。
      </p>

      <el-form label-position="top">
        <div class="form-grid">
          <el-form-item label="启用告警">
            <el-switch v-model="alertForm.enabled" />
          </el-form-item>
          <el-form-item label="今日流量阈值（MB / 隧道）">
            <el-input-number
              v-model="alertForm.trafficThresholdMb"
              :min="0"
              :max="1000000"
              controls-position="right"
              style="width: 100%"
            />
          </el-form-item>
        </div>

        <div class="form-grid">
          <el-form-item label="节点离线告警">
            <el-switch v-model="alertForm.nodeOffline" />
          </el-form-item>
          <el-form-item label="隧道离线告警">
            <el-switch v-model="alertForm.tunnelOffline" />
          </el-form-item>
        </div>

        <div class="divider"></div>
        <div class="section-subtitle">Webhook</div>

        <el-form-item label="Webhook URL">
          <el-input v-model="alertForm.webhookUrl" placeholder="https://..." />
        </el-form-item>
        <div class="form-grid">
          <el-form-item label="Webhook 类型">
            <el-select v-model="alertForm.webhookType" style="width: 100%">
              <el-option label="通用 JSON" value="generic" />
              <el-option label="钉钉机器人" value="dingtalk" />
              <el-option label="企业微信机器人" value="wecom" />
            </el-select>
          </el-form-item>
          <el-form-item label="签名密钥（钉钉可选）">
            <el-input
              v-model="alertForm.webhookSecret"
              type="password"
              show-password
              placeholder="留空保持不变"
            />
          </el-form-item>
        </div>

        <div class="divider"></div>
        <div class="section-subtitle">邮件</div>

        <el-form-item label="启用邮件通知">
          <el-switch v-model="alertForm.emailEnabled" />
        </el-form-item>
        <div class="form-grid">
          <el-form-item label="SMTP 主机">
            <el-input v-model="alertForm.emailHost" placeholder="smtp.example.com" />
          </el-form-item>
          <el-form-item label="端口">
            <el-input-number
              v-model="alertForm.emailPort"
              :min="1"
              :max="65535"
              controls-position="right"
              style="width: 100%"
            />
          </el-form-item>
        </div>
        <div class="form-grid">
          <el-form-item label="用户名">
            <el-input v-model="alertForm.emailUsername" />
          </el-form-item>
          <el-form-item label="密码 / 授权码">
            <el-input
              v-model="alertForm.emailPassword"
              type="password"
              show-password
              placeholder="留空保持不变"
            />
          </el-form-item>
        </div>
        <div class="form-grid">
          <el-form-item label="发件人">
            <el-input v-model="alertForm.emailFrom" placeholder="frp@example.com" />
          </el-form-item>
          <el-form-item label="收件人">
            <el-input v-model="alertForm.emailTo" placeholder="a@example.com,b@example.com" />
          </el-form-item>
        </div>
        <el-form-item label="SSL（465 端口通常开启）">
          <el-switch v-model="alertForm.emailSsl" />
        </el-form-item>

        <div class="settings-actions">
          <el-button type="primary" :loading="alertSaving" @click="saveAlertSettings">
            保存告警设置
          </el-button>
          <el-button :loading="alertTesting" @click="testAlert">发送测试通知</el-button>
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

    <el-dialog v-model="testVisible" title="测试通知结果" width="480px">
      <ul class="test-results m3-body">
        <li v-for="item in testResults" :key="item">{{ item }}</li>
      </ul>
      <template #footer>
        <el-button type="primary" @click="testVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import { settingsApi } from '@/api/settings'
import { alertApi } from '@/api/alert'
import type { AlertSettings } from '@/types'

const loading = ref(false)
const saving = ref(false)

const form = reactive({
  sensitivePorts: '',
  reservedSubdomains: '',
  installTokenTtl: 600,
  frpcVersion: '',
  frpcDownloadBase: ''
})

const alertLoading = ref(false)
const alertSaving = ref(false)
const alertTesting = ref(false)
const testVisible = ref(false)
const testResults = ref<string[]>([])
const alertForm = reactive<AlertSettings>({
  enabled: false,
  nodeOffline: true,
  tunnelOffline: true,
  trafficThresholdMb: 0,
  webhookUrl: '',
  webhookType: 'generic',
  webhookSecret: '',
  emailEnabled: false,
  emailHost: '',
  emailPort: 465,
  emailUsername: '',
  emailPassword: '',
  emailFrom: '',
  emailTo: '',
  emailSsl: true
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

async function loadAlertSettings() {
  alertLoading.value = true
  try {
    Object.assign(alertForm, await alertApi.getSettings())
  } finally {
    alertLoading.value = false
  }
}

async function saveAlertSettings() {
  alertSaving.value = true
  try {
    await alertApi.updateSettings({ ...alertForm })
    ElMessage.success('告警设置已保存')
    await loadAlertSettings()
  } finally {
    alertSaving.value = false
  }
}

async function testAlert() {
  alertTesting.value = true
  try {
    const result = await alertApi.test()
    testResults.value = result.results
    testVisible.value = true
  } finally {
    alertTesting.value = false
  }
}

onMounted(async () => {
  await Promise.all([load(), loadAlertSettings()])
})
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

.alert-desc {
  margin: 6px 0 20px;
  line-height: 1.6;
}

.divider {
  margin: 24px 0;
  border-top: 1px solid var(--m3-surface-container-high);
}

.section-subtitle {
  margin-bottom: 14px;
  font-size: 14px;
  font-weight: 600;
  color: var(--m3-on-surface-variant);
}

.test-results {
  margin: 0;
  padding-left: 20px;
  line-height: 2;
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
