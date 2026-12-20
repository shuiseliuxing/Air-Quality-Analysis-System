import request from './request'

export function login(data) { return request.post('/auth/login', data) }
export function register(data) { return request.post('/auth/register', data) }
export function getProfile() { return request.get('/user/profile') }
export function updateProfile(data) { return request.put('/user/profile', data) }
export function changePassword(data) { return request.put('/user/password', data) }
export function updateMemory(memory) { return request.put('/user/memory', { memory }) }
export function deleteAccount(password) { return request.delete('/user/account', { data: { password } }) }
export function getUserCity() { return request.get('/user/city') }
export function updateUserCity(city) { return request.put('/user/city', { city }) }
export function updateLocationFromCoordinates(longitude, latitude) {
  return request.post('/user/location', { longitude, latitude })
}
