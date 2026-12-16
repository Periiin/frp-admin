import { del, get, post } from '@/utils/request'
import type { CustomDomain } from '@/types'

export const domainApi = {
  list: (tunnelId: number) => get<CustomDomain[]>(`/tunnels/${tunnelId}/domains`),
  add: (tunnelId: number, domain: string) =>
    post<CustomDomain>(`/tunnels/${tunnelId}/domains`, { domain }),
  verify: (id: number) =>
    post<{ verified: boolean; message: string }>(`/domains/${id}/verify`),
  issueCert: (id: number) => post<CustomDomain>(`/domains/${id}/issue-cert`),
  remove: (id: number) => del<void>(`/domains/${id}`)
}
