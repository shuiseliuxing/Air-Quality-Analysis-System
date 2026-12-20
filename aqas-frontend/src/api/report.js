import request from './request'

export function generateReport() { return request.post('/report/generate') }
export function getReports(page, size) { return request.get('/report/reports', { params: { page, size } }) }
export function getReportDetail(id) { return request.get(`/report/reports/${id}`) }
export function getUnreadCount() { return request.get('/report/unread-count') }
export function markRead(id) { return request.put(`/report/reports/${id}/read`) }
export function markAllRead() { return request.put('/report/reports/read-all') }
export function deleteReport(id) { return request.delete(`/report/reports/${id}`) }
export function deleteReportsBatch(ids) { return request.delete('/report/reports/batch', { data: ids }) }
export function getSubscription() { return request.get('/report/subscription') }
export function setSubscription(subscribed) { return request.put('/report/subscription', { subscribed }) }