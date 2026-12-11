import { del, get, post, put } from '@/utils/request'
import type { PageResult, Role, User, UserStatus } from '@/types'

export interface UserCreatePayload {
  username: string
  password: string
  displayName?: string
  role?: Role
  maxTunnels?: number
  maxPorts?: number
  bandwidthLimit?: string
  monthlyTrafficMb?: number
}

export interface UserUpdatePayload {
  displayName?: string
  role?: Role
  maxTunnels?: number
  maxPorts?: number
  bandwidthLimit?: string
  monthlyTrafficMb?: number
}

export const userApi = {
  page: (params: { page?: number; size?: number; keyword?: string }) =>
    get<PageResult<User>>('/users', params),
  create: (data: UserCreatePayload) => post<User>('/users', data),
  update: (id: number, data: UserUpdatePayload) => put<User>(`/users/${id}`, data),
  updateStatus: (id: number, status: UserStatus) => put<void>(`/users/${id}/status`, { status }),
  resetPassword: (id: number) => post<{ password: string }>(`/users/${id}/reset-password`),
  remove: (id: number) => del<void>(`/users/${id}`)
}
