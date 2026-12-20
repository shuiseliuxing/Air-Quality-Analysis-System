import request from './request'

export function uploadFile(file) {
  const formData = new FormData()
  formData.append('file', file)
  return request.post('/file/upload', formData, { headers: { 'Content-Type': 'multipart/form-data' } })
}
export function parseFile(fileId) { return request.post(`/file/parse/${fileId}`) }
export function getFiles() { return request.get('/file/list') }
export function deleteFile(fileId) { return request.delete(`/file/${fileId}`) }
export function getFieldMapping(fileId) { return request.get(`/file/mapping/${fileId}`) }
export function confirmMapping(fileId, mapping) { return request.post(`/file/confirm-mapping/${fileId}`, mapping) }
