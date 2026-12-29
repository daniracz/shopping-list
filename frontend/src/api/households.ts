import { api } from './client.ts'

export type Role = 'OWNER' | 'MEMBER'

export interface HouseholdSummary {
  id: string
  name: string
  myRole: Role
  memberCount: number
}

export interface Member {
  userId: string
  displayName: string
  role: Role
  joinedAt: string
}

export interface HouseholdDetail {
  id: string
  name: string
  myRole: Role
  createdAt: string
  members: Member[]
}

export interface Invite {
  token: string
  expiresAt: string
}

export interface InvitePreview {
  householdId: string
  householdName: string
  invitedBy: string
  expiresAt: string
  alreadyMember: boolean
}

export const listHouseholds = () => api<HouseholdSummary[]>('/api/households')

export const createHousehold = (name: string) =>
  api<HouseholdDetail>('/api/households', { method: 'POST', body: JSON.stringify({ name }) })

export const getHousehold = (id: string) => api<HouseholdDetail>(`/api/households/${id}`)

export const createInvite = (id: string) => api<Invite>(`/api/households/${id}/invites`, { method: 'POST' })

export const leaveHousehold = (id: string) => api<void>(`/api/households/${id}/members/me`, { method: 'DELETE' })

export const removeMember = (id: string, userId: string) =>
  api<void>(`/api/households/${id}/members/${userId}`, { method: 'DELETE' })

export const previewInvite = (token: string) => api<InvitePreview>(`/api/invites/${encodeURIComponent(token)}`)

export const acceptInvite = (token: string) =>
  api<HouseholdDetail>(`/api/invites/${encodeURIComponent(token)}/accept`, { method: 'POST' })

export const inviteUrl = (token: string) => `${window.location.origin}/invite/${encodeURIComponent(token)}`
