import { agents } from './labels'

const transport = {
  400: '填写的内容有误，请检查表单后重试。',
  401: '登录已失效，请重新登录后继续。',
  403: '你没有权限执行此操作。',
  404: '找不到该记录，它可能已被删除。请返回列表刷新。',
  409: '这项操作与现有记录冲突，请检查后重试。',
  413: '文件太大，请缩小文件后再上传。',
  422: '这条记录当前无法执行此操作，请刷新后再试。',
  429: '操作过于频繁，请稍等片刻再试。',
  502: '暂时连不上评审服务，请稍后重试。',
  503: '评审服务暂时不可用，请稍后重试。',
  504: '评审服务响应超时，请稍后重试。',
}

const business = {
  40002: '这一页无法加载，请返回列表首页。',
  40003: '请选择 Java 源文件或 ZIP 归档。',
  40004: '文件太大，请缩小文件后再上传。',
  40005: 'ZIP 中含有无法安全解压的内容，请重新打包后上传。',
  40101: transport[401],
  40102: transport[401],
  40103: '用户名或密码不正确，请检查后重试。',
  40901: '该用户名已被使用，请换一个。',
  42203: '请至少选择一个评审维度。',
  42204: '规则评审仅支持 Java。此范围内的其他语言可使用 AI 评审。',
  42205: '请选择已识别且可评审的源代码文件。',
  50301: '暂时连不上 AI 服务，请稍后重试。',
  50302: '暂时无法调用 AI 模型，请检查系统设置后重试。',
}

const taskReasons = {
  LLM_QUOTA_EXCEEDED: 'AI 账户额度或余额不足，请在模型提供方充值或补充额度后重试。',
  LLM_RATE_LIMIT: '模型接收的请求过多，请稍等片刻再重试。',
  LLM_AUTH_ERROR: '模型提供方拒绝了请求，请检查系统设置中的 API Key 和模型权限。',
  LLM_NETWORK_ERROR: '与模型服务的连接不稳定或已超时，请检查网络后重试。',
  LLM_SERVER_ERROR: '模型提供方暂时无法响应，请稍后重试。',
  LLM_CONFIG_ERROR: '模型配置不完整，请在系统设置中检查模型和 API Key。',
  LLM_UNKNOWN_ERROR: '模型暂时无法完成评审，请检查系统设置后重试。',
  PARSE_ERROR: '模型返回的结果无法读取，请重试此评审维度。',
  INVALID_SCHEMA: '模型返回的问题格式不完整，请重试此评审维度。',
  NO_RESULT: '没有收到这个评审维度的结果，请重试。',
  PARSE_EMPTY: '模型没有返回有效内容，请重试此评审维度。',
  TASK_TIMEOUT: '评审超时。可以重试，或减少本次提交的文件。',
  TASK_QUEUE_FULL: '当前待处理的评审较多，请稍后重试。',
  AI_SERVICE_UNAVAILABLE: business[50301],
  AGGREGATION_ERROR: '结果汇总失败，可以重试汇总。',
  INTERNAL_ERROR: '评审暂时无法完成，请重试。如果仍失败，请联系管理员。',
  AGENT_ERROR: '这个评审维度暂时无法完成，请单独重试。',
  ALL_AGENTS_FAILED: '所有评审维度均未完成，请查看下方的原因并重试。',
}

export function friendlyDetail(message, fallback = '暂时无法完成操作，请稍后重试。') {
  if (typeof message !== 'string' || !/[\u3400-\u9fff]/u.test(message)
      || /[<>\r\n]|\b(?:[\w.$]*Exception|Traceback|[\w.$]*Error)\b|\b[A-Z]{2,}(?:_[A-Z0-9]+)+\b/u.test(message)) {
    return fallback
  }
  return message.trim().replace(/Agent/g, '评审维度')
}

export function requestErrorMessage(body, status, networkCode) {
  if (business[body?.code]) return business[body.code]
  if (networkCode === 'ECONNABORTED' || networkCode === 'ETIMEDOUT') return '等待服务响应超时，请稍后重试。'
  if (!status) return '暂时连不上评审服务，请检查网络后重试。'
  if (status >= 500) return transport[status] || '服务暂时无法完成操作，请稍后重试。'
  return friendlyDetail(body?.message, transport[status] || '暂时无法完成操作，请稍后重试。')
}

export function taskErrorMessage(code, message) {
  if (code === 'LLM_NETWORK_ERROR' && /超时/.test(message || '')) return '等待模型响应超时，请检查网络后重试。'
  return taskReasons[code] || friendlyDetail(message, '这个评审步骤暂时无法完成，请重试。')
}

export function readableTaskText(message, fallback) {
  const text = String(message || '')
    .replace(/\b(?:BugAgent|SecurityAgent|PerformanceAgent|QualityAgent)\b/g, name => agents[name])
    .replace(/\b[A-Z]{2,}(?:_[A-Z0-9]+)+\b/g, code => taskReasons[code] || '原因暂不可用')
  return friendlyDetail(text, fallback)
}
