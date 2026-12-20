function sanitizeFilename(name) {
  return String(name || 'export').replace(/[\\/:*?"<>|]+/g, '_').trim() || 'export'
}

export function downloadTextFile(filename, content, mimeType = 'text/plain;charset=utf-8') {
  const blob = new Blob([content], { type: mimeType })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = sanitizeFilename(filename)
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}

export function downloadMarkdown(filename, markdown) {
  const finalName = filename.endsWith('.md') ? filename : `${filename}.md`
  downloadTextFile(finalName, markdown || '', 'text/markdown;charset=utf-8')
}

export function printPageWithTitle(title) {
  const prevTitle = document.title
  if (title) document.title = sanitizeFilename(title)
  const restore = () => {
    document.title = prevTitle
    window.removeEventListener('afterprint', restore)
  }
  window.addEventListener('afterprint', restore)
  window.print()
  // 兜底：部分浏览器取消打印时 afterprint 可能延迟或未触发
  setTimeout(restore, 1500)
}

/**
 * 生成使用当天日期的室内空气质量示例 CSV（带 UTF-8 BOM，Excel 打开不乱码；
 * 上传后既可用于数据分析，也可直接满足“当日有监测数据”的融合预警报告条件）。
 */
export function downloadSampleAirQualityCsv() {
  const now = new Date()
  const yyyy = now.getFullYear()
  const mm = String(now.getMonth() + 1).padStart(2, '0')
  const dd = String(now.getDate()).padStart(2, '0')
  const today = `${yyyy}-${mm}-${dd}`

  const header = '采样时间,城市,位置类型,PM2.5,PM10,SO2,NO2,O3,CO,甲醛,TVOC,温度,湿度'
  const rows = [
    [`${today} 08:00:00`, '北京', 'indoor', 32, 51, 6, 28, 42, 0.5, 0.06, 0.34, 21.5, 48],
    [`${today} 09:00:00`, '北京', 'indoor', 38, 58, 7, 31, 48, 0.6, 0.07, 0.39, 22.1, 47],
    [`${today} 10:00:00`, '北京', 'indoor', 46, 69, 8, 35, 56, 0.6, 0.09, 0.48, 23.0, 45],
    [`${today} 11:00:00`, '北京', 'indoor', 54, 78, 8, 38, 65, 0.7, 0.10, 0.55, 24.2, 43],
    [`${today} 12:00:00`, '北京', 'indoor', 68, 95, 9, 44, 74, 0.9, 0.11, 0.63, 25.4, 41],
    [`${today} 13:00:00`, '北京', 'indoor', 82, 114, 10, 49, 86, 1.1, 0.12, 0.68, 26.1, 40],
    [`${today} 14:00:00`, '北京', 'indoor', 79, 108, 10, 46, 92, 1.0, 0.11, 0.64, 26.3, 39],
    [`${today} 15:00:00`, '北京', 'indoor', 63, 89, 8, 39, 81, 0.8, 0.09, 0.52, 25.2, 42],
    [`${today} 16:00:00`, '北京', 'indoor', 51, 74, 7, 34, 68, 0.7, 0.08, 0.45, 24.0, 44],
    [`${today} 17:00:00`, '北京', 'indoor', 44, 66, 7, 32, 59, 0.6, 0.07, 0.41, 23.2, 46],
    [`${today} 18:00:00`, '北京', 'indoor', 58, 83, 8, 42, 52, 0.8, 0.08, 0.49, 22.8, 49],
    [`${today} 19:00:00`, '北京', 'indoor', 41, 61, 6, 33, 45, 0.6, 0.07, 0.38, 22.3, 50]
  ]
  const csv = '\uFEFF' + [header, ...rows.map(r => r.join(','))].join('\r\n')
  downloadTextFile(`AQAS室内空气质量示例_${today}.csv`, csv, 'text/csv;charset=utf-8')
}
