export const taskStatus = {
  PENDING: '等待中', PREPROCESSING: '预处理中', REVIEWING: '评审中', AGGREGATING: '汇总中',
  COMPLETED: '已完成', FAILED: '失败', CANCELLED: '已取消',
}
export const agentStatus = { PENDING: '等待中', RUNNING: '执行中', SUCCESS: '成功', FAILED: '失败', SKIPPED: '已跳过' }
export const issueStatus = { OPEN: '待处理', CONFIRMED: '已确认', FALSE_POSITIVE: '误报', FIXED: '已修复' }
export const categories = { BUG: '功能缺陷', SECURITY: '安全风险', PERFORMANCE: '性能问题', QUALITY: '代码质量' }
export const severities = { CRITICAL: '严重', HIGH: '高', MEDIUM: '中', LOW: '低', INFO: '提示' }
export const changeRisks = { ...severities, UNDETERMINED: '待判定' }
export const modes = { RULE: '规则评审', AI: 'AI 评审' }
export const conclusions = { PASS: '通过', WARNING: '需关注', WARN: '需关注', FAIL: '需修复' }
export const agents = {
  ProjectAnalysisAgent: '项目级分析',
  BugAgent: '功能缺陷', SecurityAgent: '安全风险', PerformanceAgent: '性能问题', QualityAgent: '代码质量',
}
export const changeAgents = { ...agents, ChangeImpactAgent: '变更影响', TestImpactAgent: '测试影响' }
export const terminal = new Set(['COMPLETED', 'FAILED', 'CANCELLED'])
export const selectOptions = (labels, allLabel) => [
  ...(allLabel ? [{ value: '', label: allLabel }] : []),
  ...Object.entries(labels).map(([value, label]) => ({ value, label })),
]
export const number = value => value == null ? '—' : new Intl.NumberFormat('zh-CN').format(value)
export const dateTime = value => value ? String(value).replace('T', ' ').slice(0, 16) : '—'
export const duration = value => value == null ? '—' : value < 1000 ? `${value} ms` : `${(value / 1000).toFixed(1)} s`

export const languages = {
  java: 'Java', kotlin: 'Kotlin', python: 'Python', javascript: 'JavaScript', typescript: 'TypeScript',
  jsx: 'JSX', tsx: 'TSX', vue: 'Vue', go: 'Go', rust: 'Rust', c: 'C', cpp: 'C++', csharp: 'C#',
  php: 'PHP', ruby: 'Ruby', swift: 'Swift', sql: 'SQL', bash: 'Shell', unknown: '未知',
}
export const fileKinds = {
  SOURCE: '源代码', TEST: '测试', CONFIG: '配置', BUILD_MANIFEST: '依赖 / 构建', DOCUMENTATION: '文档',
  GENERATED: '生成产物', VENDOR: '第三方依赖', BINARY: '二进制或非 UTF-8', UNKNOWN: '未知类型',
}
export const ignoreReasons = {
  VENDOR_DIRECTORY: '第三方目录', BUILD_OUTPUT: '构建产物目录', GITIGNORE: '命中 .gitignore',
  NON_UTF8_OR_BINARY: '编码或二进制内容', UNRECOGNIZED_LANGUAGE: '无法确认语言', EMPTY_FILE: '空文件',
  SENSITIVE_FILE: '敏感文件类型', GENERATED_FILE: '生成文件',
}
export const languageLabel = file => languages[file?.language || (file?.isJava ? 'java' : 'unknown')] || file?.language
