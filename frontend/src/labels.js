export const taskStatus = {
  PENDING: '等待中', PREPROCESSING: '预处理中', REVIEWING: '评审中', AGGREGATING: '汇总中',
  COMPLETED: '已完成', FAILED: '失败', CANCELLED: '已取消',
}
export const agentStatus = { PENDING: '等待中', RUNNING: '执行中', SUCCESS: '成功', FAILED: '失败', SKIPPED: '已跳过' }
export const issueStatus = { OPEN: '待处理', CONFIRMED: '已确认', FALSE_POSITIVE: '误报', FIXED: '已修复' }
export const categories = { BUG: '功能缺陷', SECURITY: '安全风险', PERFORMANCE: '性能问题', QUALITY: '代码质量' }
export const severities = { CRITICAL: '严重', HIGH: '高', MEDIUM: '中', LOW: '低', INFO: '提示' }
export const modes = { RULE: '规则评审', AI: 'AI 评审' }
export const conclusions = { PASS: '通过', WARNING: '需关注', WARN: '需关注', FAIL: '需修复' }
export const agents = {
  BugAgent: '功能缺陷', SecurityAgent: '安全风险', PerformanceAgent: '性能问题', QualityAgent: '代码质量',
}
export const terminal = new Set(['COMPLETED', 'FAILED', 'CANCELLED'])
export const selectOptions = (labels, allLabel) => [
  ...(allLabel ? [{ value: '', label: allLabel }] : []),
  ...Object.entries(labels).map(([value, label]) => ({ value, label })),
]
export const number = value => value == null ? '—' : new Intl.NumberFormat('zh-CN').format(value)
export const dateTime = value => value ? String(value).replace('T', ' ').slice(0, 16) : '—'
export const duration = value => value == null ? '—' : value < 1000 ? `${value} ms` : `${(value / 1000).toFixed(1)} s`
