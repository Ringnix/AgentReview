import axios from 'axios'
import { ref } from 'vue'
import { requestErrorMessage } from './friendly-errors'

const sessionKey = 'agentreview.session'
export const token = ref(sessionStorage.getItem(sessionKey))
export const account = ref(null)

export function setSession(value) {
  token.value = value?.token ?? null
  account.value = value?.user ?? null
  if (token.value) sessionStorage.setItem(sessionKey, token.value)
  else sessionStorage.removeItem(sessionKey)
}

const client = axios.create({ baseURL: '/api', timeout: 30_000 })
client.interceptors.request.use(config => {
  if (token.value) config.headers.Authorization = `Bearer ${token.value}`
  return config
})

client.interceptors.response.use(undefined, async error => {
  if (error.response?.status === 401 && !error.config?.url?.startsWith('/auth/')) {
    setSession(null)
  }
  let body = error.response?.data
  if (body instanceof Blob && body.type.includes('json')) {
    try { body = JSON.parse(await body.text()) } catch { body = null }
  }
  const message = requestErrorMessage(body, error.response?.status, error.code)
  throw new Error(message, { cause: error })
})

export async function api(method, url, data, params) {
  const response = await client.request({ method, url, data, params })
  if (response.data?.code !== 0) throw new Error(requestErrorMessage(response.data, response.status))
  return response.data.data
}

export async function downloadReport(taskId) {
  const response = await client.get(`/reports/${taskId}/export`, {
    params: { format: 'md' }, responseType: 'blob',
  })
  saveDownload(response.data, `review-${taskId}.md`)
}

export async function downloadChangeRiskReport(reportId, comparisonId) {
  const route = '/change-impact/reports'
  if (comparisonId) {
    const response = await client.post(`${route}/compare/export`, {
      baselineId: reportId, comparisonId,
    }, { responseType: 'blob' })
    saveDownload(response.data, `change-risk-comparison-${reportId}-${comparisonId}.md`)
  } else {
    const response = await client.get(`${route}/${reportId}/export`, { responseType: 'blob' })
    saveDownload(response.data, `change-risk-report-${reportId}.md`)
  }
}

function saveDownload(blob, filename) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
