import { randomUUID } from 'node:crypto'
import { expect, test } from '@playwright/test'

const code = `public class RuleSample {
    public void sample() {
        try {
            Integer.parseInt("sample");
        } catch (NumberFormatException ex) {
        }
    }
}`

function credentials() {
  return { username: `t${randomUUID().replaceAll('-', '').slice(0, 14)}`, password: 'Review-test-25!' }
}

async function createSession(page, request, account = credentials()) {
  const registered = await request.post('/api/auth/register', { data: account })
  expect(registered.ok()).toBeTruthy()
  const login = await request.post('/api/auth/login', { data: account })
  expect(login.ok()).toBeTruthy()
  const payload = await login.json()
  await page.addInitScript(token => sessionStorage.setItem('agentreview.session', token), payload.data.token)
  return payload.data.token
}

async function createProject(request, token, name) {
  const result = await request.post('/api/projects', { data: { name }, headers: { Authorization: `Bearer ${token}` } })
  expect(result.ok()).toBeTruthy()
  return (await result.json()).data.id
}

test('浏览器完成注册、项目、规则评审、证据反馈和报告导出', async ({ page }, testInfo) => {
  const account = credentials()
  await page.goto('/projects')
  await expect(page.getByRole('heading', { name: '登录工作台' })).toBeVisible()
  const username = page.getByLabel('用户名')
  const usernameField = page.locator('.uiverse-login-field').filter({ has: username })
  await expect(page.getByText('提交 Java 源码，按维度查看问题、证据和修改建议。')).toHaveCount(0)
  await expect(page.locator('.login-showcase .brand')).toBeVisible()
  await expect(page.locator('.login-showcase .bounce-cards__card')).toHaveCount(0)
  await expect(page.locator('.login-showcase .dot-grid')).toBeVisible()
  await username.hover()
  await expect(usernameField).toHaveCSS('border-top-color', 'rgb(236, 237, 236)')
  await username.click()
  await expect(usernameField).toHaveCSS('border-top-color', 'rgb(45, 121, 243)')
  await page.getByRole('button', { name: '创建账号' }).click()
  await page.getByLabel('用户名').fill(account.username)
  await page.getByLabel('显示名称').fill('评审成员')
  await page.getByLabel('密码', { exact: true }).fill(account.password)
  await page.getByRole('button', { name: '创建并登录' }).click()
  await expect(page).toHaveURL(/\/projects$/)
  await page.getByRole('button', { name: '新建项目' }).click()
  await page.getByLabel('项目名称').fill('Java 评审样例')
  await page.getByRole('button', { name: '保存项目' }).click()
  await expect(page.getByRole('heading', { name: 'Java 评审样例' })).toBeVisible()
  await page.getByRole('button', { name: '编辑' }).click()
  await page.getByLabel('项目说明').fill('前端联调，评审自编片段')
  await page.getByRole('button', { name: '保存项目' }).click()
  await expect(page.getByText('前端联调，评审自编片段')).toBeVisible()
  await page.getByRole('link', { name: '项目列表' }).click()
  const search = page.getByRole('searchbox', { name: '搜索项目' })
  const searchField = page.locator('.review-search-field').filter({ has: search })
  await search.hover()
  await expect(searchField).toHaveCSS('border-top-color', 'rgb(236, 237, 236)')
  await search.click()
  await expect(searchField).toHaveCSS('border-top-color', 'rgb(45, 121, 243)')
  await search.fill('无匹配项目')
  await search.press('Enter')
  await expect(page.getByText('没有符合条件的项目')).toBeVisible()
  await search.fill('Java 评审样例')
  await page.getByRole('button', { name: '搜索' }).click()
  await page.getByRole('link', { name: 'Java 评审样例' }).click()
  await page.getByRole('link', { name: '评审此项目' }).click()
  await page.getByLabel('文件名').fill('RuleSample.java')
  await page.getByLabel('Java 源码').fill(code)
  await page.getByLabel('评审模式').selectOption('RULE')
  await page.getByRole('button', { name: '开始评审' }).click()
  await expect(page.getByText('已完成', { exact: true })).toBeVisible({ timeout: 20_000 })
  await page.getByRole('button', { name: '展开日志' }).click()
  await expect(page.getByText('预处理完成', { exact: false })).toBeVisible()
  await page.getByRole('link', { name: '查看问题' }).click()
  await expect(page.getByRole('heading', { name: /评审结果 #/ })).toBeVisible()
  const first = page.locator('tbody tr button').first()
  await first.click()
  const drawer = page.getByRole('dialog', { name: '问题详情' })
  await expect(drawer.getByRole('heading', { name: '证据' })).toBeVisible()
  await drawer.getByRole('button', { name: '定位源码行' }).click()
  await expect(drawer.locator('.code-line.highlight').first()).toBeVisible()
  await drawer.getByLabel('处理状态').selectOption('CONFIRMED')
  await drawer.getByRole('button', { name: '保存状态' }).click()
  await expect(page.getByText('问题状态已更新')).toBeVisible()
  await drawer.getByRole('button', { name: '关闭此对话框' }).click()
  await page.getByRole('main').getByLabel('问题状态').selectOption('CONFIRMED')
  await expect(page.locator('tbody tr')).toHaveCount(1)
  await page.getByRole('main').getByRole('link', { name: '查看报告' }).click()
  await expect(page.getByRole('heading', { name: '评审结论' })).toBeVisible()
  const downloadEvent = page.waitForEvent('download')
  await page.getByRole('button', { name: '导出 Markdown' }).click()
  const download = await downloadEvent
  expect(download.suggestedFilename()).toMatch(/review-\d+\.md/)
  expect(await download.failure()).toBeNull()
  const id = page.url().split('/').at(-1)
  await page.getByRole('link', { name: '返回报告历史' }).click()
  const reportKeyword = page.getByRole('searchbox', { name: '报告关键词' })
  await reportKeyword.fill('没有对应的描述')
  await reportKeyword.press('Enter')
  await expect(page.getByText('没有符合条件的报告')).toBeVisible()
  await reportKeyword.fill('前端联调')
  await page.getByRole('search', { name: '历史报告查询' }).getByRole('button', { name: '搜索' }).click()
  await expect(page.locator('tbody tr')).toHaveCount(1)
  await expect(page.locator('tbody tr')).toContainText(`任务 #${id}`)
  await page.getByRole('navigation', { name: '主导航' }).getByRole('link', { name: '工作台' }).click()
  await expect(page.getByRole('heading', { name: '近期任务' })).toBeVisible()
  await page.locator('.bounce-cards__card').last().hover()
  await expect(page.locator('.bounce-cards__card').last()).toHaveAttribute('data-active', '')
  await expect(page.getByRole('main').getByRole('link', { name: 'Java 评审样例' })).toBeVisible()
  if (process.env.AGENTREVIEW_CAPTURE) {
    await expect(page.getByText('问题状态已更新')).toBeHidden()
    await page.screenshot({ path: testInfo.outputPath('dashboard.png'), fullPage: true })
  }
  await page.getByRole('button', { name: '退出登录' }).click()
  await expect(page.getByRole('heading', { name: '登录工作台' })).toBeVisible()
  await page.goto('/reports')
  await expect(page).toHaveURL(/\/login\?next=/)
})

test('ZIP 归档上传并展示项目内的 Java 文件', async ({ page, request }) => {
  const token = await createSession(page, request)
  const projectId = await createProject(request, token, 'ZIP 检查项目')
  // 仅包含 src/ZipSample.java 的原创建模样例。
  const fixture = 'UEsDBBQAAAAIABKbjV0Xo8mEPgAAADoAAAASAAAAc3JjL1ppcFNhbXBsZS5qYXZhKihNyslMVkjOSSwuVojKLAhOzC3ISVWoViiASGTmlSgUZ1alamgqVCsUpZaUFuUpGFor1CrUAgAAAP//AwBQSwECFAAUAAAACAASm41dF6PJhD4AAAA6AAAAEgAAAAAAAAAAAAAAAAAAAAAAc3JjL1ppcFNhbXBsZS5qYXZhUEsFBgAAAAABAAEAQAAAAG4AAAAAAA=='
  await page.goto(`/review?projectId=${projectId}`)
  await page.getByRole('button', { name: 'ZIP 归档' }).click()
  await page.locator('input[type=file]').setInputFiles({
    name: 'java-sample.zip', mimeType: 'application/zip', buffer: Buffer.from(fixture, 'base64'),
  })
  await page.getByRole('button', { name: '上传并查看文件' }).click()
  await expect(page.getByText('已接收 1 个 Java 文件')).toBeVisible()
  await page.getByLabel('评审范围').selectOption('FILES')
  await expect(page.getByLabel('src/ZipSample.java')).toBeVisible()
})

test('多文件上传和指定文件评审，移动端可导航并保存资料', async ({ page, request }) => {
  const token = await createSession(page, request)
  const projectId = await createProject(request, token, '范围联调项目')
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto(`/review?projectId=${projectId}`)
  await page.getByRole('button', { name: 'Java 文件' }).click()
  await page.locator('input[type=file]').setInputFiles([
    { name: 'RuleSample.java', mimeType: 'text/plain', buffer: Buffer.from(code) },
    { name: 'Other.java', mimeType: 'text/plain', buffer: Buffer.from('public class Other {}') },
  ])
  await page.getByRole('button', { name: '上传并查看文件' }).click()
  await expect(page.getByText('已接收 2 个 Java 文件')).toBeVisible()
  await page.getByLabel('评审范围').selectOption('FILES')
  await page.getByLabel('RuleSample.java').check()
  await page.getByLabel('评审模式').selectOption('RULE')
  await page.getByRole('button', { name: '开始评审' }).click()
  await expect(page.getByText('已完成', { exact: true })).toBeVisible({ timeout: 20_000 })
  await expect(page.locator('.facts div').filter({ hasText: '评审文件' }).locator('dd')).toHaveText('1')
  await page.getByRole('button', { name: '切换导航' }).click()
  await page.getByRole('link', { name: '系统设置' }).click()
  await page.getByLabel('显示名称').fill('联调成员')
  await page.getByLabel('邮箱').fill('review-test@example.test')
  await page.getByRole('button', { name: '保存资料' }).click()
  await expect(page.getByText('个人资料已保存')).toBeVisible()
  await page.getByLabel('模型提供方').selectOption('DEEPSEEK')
  await page.getByLabel('模型 ID').fill('deepseek-flash')
  await page.getByRole('button', { name: '保存模型' }).click()
  await expect(page.getByText('评审模型已保存')).toBeVisible()
  await page.reload()
  await expect(page.getByLabel('模型提供方')).toHaveValue('DEEPSEEK')
  await expect(page.getByLabel('模型 ID')).toHaveValue('deepseek-flash')
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
})

test('AI 评审任务可在页面取消并重试', async ({ page, request }) => {
  const token = await createSession(page, request)
  const config = await request.get('/api/admin/review-mode', { headers: { Authorization: `Bearer ${token}` } })
  const mode = (await config.json()).data
  test.skip(!mode?.aiModeAvailable || process.env.AGENTREVIEW_TEST_AI !== '1', '需启动 AI 服务并显式启用真实 GLM 测试')
  const projectId = await createProject(request, token, 'AI 任务恢复')
  await page.goto(`/review?projectId=${projectId}`)
  await page.getByLabel('Java 源码').fill(code)
  await page.getByLabel('评审模式').selectOption('AI')
  await expect(page.getByText('AI 模式会将本次选定的 Java 源码发送至 GLM 服务。')).toBeVisible()
  await page.getByRole('button', { name: '开始评审' }).click()
  await page.getByRole('button', { name: '取消评审' }).click()
  await page.getByRole('dialog', { name: '取消评审' }).getByRole('button', { name: '取消评审' }).click()
  await expect(page.getByText('已取消', { exact: true })).toBeVisible()
  const taskUrl = page.url()
  await page.getByRole('button', { name: '重试整个任务' }).click()
  await expect(page.getByText('已完成', { exact: true })).toBeVisible({ timeout: 40_000 })
  expect(page.url()).toBe(taskUrl)
  await expect(page.locator('tbody').getByText('成功', { exact: true }).first()).toBeVisible()
})
