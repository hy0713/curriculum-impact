export async function api(path, data, method = data === undefined ? 'GET' : 'POST', file = false) {
  const multipart = data instanceof FormData
  const response = await fetch('/api' + path, {
    method,
    headers: multipart || data === undefined ? {} : { 'Content-Type': 'application/json' },
    body: multipart ? data : JSON.stringify(data),
  })
  if (!response.ok) {
    const problem = await response.json().catch(() => ({}))
    throw new Error(problem.detail || '请求失败（' + response.status + '）')
  }
  if (file) return response.blob()
  const text = await response.text()
  return text ? JSON.parse(text) : null
}

export async function downloadReport(data, focus, mode) {
  const [path, title] =
    mode === 'comparison'
      ? ['/scenarios/compare/report', '试调方案比较']
      : mode
        ? ['/scenarios/report', '课程试调校验']
        : ['/reports/html' + (focus ? '?focus=' + encodeURIComponent(focus) : ''), '课程变更影响分析']
  const link = document.createElement('a')
  link.href = URL.createObjectURL(await api(path, data, 'POST', true))
  link.download = title + '报告.html'
  link.click()
  setTimeout(() => URL.revokeObjectURL(link.href), 1000)
}
