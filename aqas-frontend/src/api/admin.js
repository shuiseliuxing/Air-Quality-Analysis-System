import request from './request'

export function getDashboard() { return request.get('/admin/dashboard') }
export function getUsers(params) { return request.get('/admin/users', { params }) }
export function updateUserStatus(id, status) { return request.put(`/admin/users/${id}/status`, { status }) }
export function resetPassword(id, password) { return request.post(`/admin/users/${id}/reset-password`, { password }) }
export function deleteUser(id) { return request.delete(`/admin/users/${id}`) }
export function getKnowledge(params) { return request.get('/admin/knowledge', { params }) }
export function uploadKnowledge(data) { return request.post('/admin/knowledge', data, { headers: { 'Content-Type': 'multipart/form-data' } }) }
export function updateKnowledge(id, data) { return request.put(`/admin/knowledge/${id}`, data) }
export function toggleKnowledgeEnabled(id, enabled) { return request.put(`/admin/knowledge/${id}/enabled`, { enabled }) }
export function getKnowledgeChunks(id) { return request.get(`/admin/knowledge/${id}/chunks`) }
export function searchTestKnowledge(data) { return request.post('/admin/knowledge/search-test', data) }
export function deleteKnowledge(id) { return request.delete(`/admin/knowledge/${id}`) }
export function revectorizeKnowledge(id) { return request.post(`/admin/knowledge/${id}/revectorize`) }
export function getStats() { return request.get('/admin/stats') }
export function getStatsTrends(days) { return request.get('/admin/stats/trends', { params: { days } }) }
export function getConfig(group) { return request.get('/admin/config', { params: { group } }) }
export function updateConfig(configs) { return request.put('/admin/config', configs) }
