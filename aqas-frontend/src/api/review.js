import request from './request'

export function getReviewOverview(days = 30) {
  return request.get('/review/overview', { params: { days } })
}

export function getReviewReports(params) {
  return request.get('/review/reports', { params })
}

export function getReviewReportDetail(id) {
  return request.get(`/review/reports/${id}`)
}

export function submitReportReview(id, data) {
  return request.put(`/review/reports/${id}`, data)
}

export function getReviewAnalyses(params) {
  return request.get('/review/analyses', { params })
}

export function getReviewAnalysisDetail(id) {
  return request.get(`/review/analyses/${id}`)
}

export function submitAnalysisReview(id, data) {
  return request.put(`/review/analyses/${id}`, data)
}

export function getReviewLogs(params) {
  return request.get('/review/logs', { params })
}
