import { get, post, put } from '@/utils/request'
import type { User } from '@/types'

export interface LoginPayload {
  username: string
  password: string
}

export interface LoginResponse {
  token: string
  user: User
}

export const authApi = {
  login: (data: LoginPayload) => post<LoginResponse>('/auth/login', data),
  logout: () => post<void>('/auth/logout'),
  me: () => get<User>('/auth/me'),
  changePassword: (data: { oldPassword: string; newPassword: string }) =>
    put<void>('/auth/password', data)
}
