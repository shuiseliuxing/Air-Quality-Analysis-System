// 城市复合串 "名|纬度,经度"（自动定位）取可读名；纯坐标串显示为“已定位”；手动 "市/区" 或纯名原样返回
export function cityLabel(city) {
  if (!city) return ''
  const name = String(city).split('|')[0]
  if (/^-?\d+(\.\d+)?,-?\d+(\.\d+)?$/.test(name)) return '已定位'
  return name
}