import { del, download, get, post, upload } from '@/utils/request'
import type {
  BackupFile,
  FrpcBinaryInfo,
  HostPortInfo,
  SystemCertStatus,
  SystemStatus
} from '@/types'

export const systemApi = {
  status: () => get<SystemStatus>('/system/status'),
  renewCert: () => post<SystemCertStatus>('/system/cert/renew'),
  ports: () => get<HostPortInfo[]>('/system/ports')
}

export const backupApi = {
  list: () => get<BackupFile[]>('/backups'),
  create: () => post<BackupFile>('/backups'),
  download: (name: string) =>
    download(`/backups/${encodeURIComponent(name)}/download`, name),
  restore: (name: string, confirm: string) =>
    post<BackupFile>(`/backups/${encodeURIComponent(name)}/restore`, { confirm }),
  remove: (name: string) => del<void>(`/backups/${encodeURIComponent(name)}`)
}

export const binaryApi = {
  list: () => get<FrpcBinaryInfo[]>('/frpc-binaries'),
  upload: (file: File, os: string, arch: string, version: string) => {
    const form = new FormData()
    form.append('file', file)
    form.append('os', os)
    form.append('arch', arch)
    if (version.trim()) {
      form.append('version', version.trim())
    }
    return upload<FrpcBinaryInfo>('/frpc-binaries', form)
  },
  remove: (filename: string) =>
    del<void>(`/frpc-binaries/${encodeURIComponent(filename)}`)
}
