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

async function selectOption(container, label, option) {
  await container.getByRole('combobox', { name: label, exact: true }).click()
  await container.getByRole('option', { name: option, exact: true }).click()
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
  await expect(usernameField).toHaveCSS('border-top-color', 'rgb(209, 209, 206)')
  await expect(usernameField).toHaveCSS('border-top-width', '2px')
  await username.click()
  await expect(usernameField).toHaveCSS('border-top-color', 'rgb(38, 38, 37)')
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
  await page.getByRole('row').filter({ hasText: 'Java 评审样例' }).click()
  await page.getByRole('link', { name: '评审此项目' }).click()
  await page.getByLabel('文件名').fill('RuleSample.java')
  await page.getByLabel('源代码').fill(code)
  await selectOption(page, '评审模式', '规则评审 · PMD / Checkstyle')
  await page.getByRole('button', { name: '开始评审' }).click()
  await expect(page.getByText('已完成', { exact: true })).toBeVisible({ timeout: 20_000 })
  await page.getByRole('button', { name: '展开日志' }).click()
  await expect(page.getByText('预处理完成', { exact: false })).toBeVisible()
  await page.getByRole('link', { name: '查看问题' }).click()
  await expect(page.getByRole('heading', { name: /评审结果 #/ })).toBeVisible()
  const first = page.locator('tbody tr button').first()
  await expect(first).toBeVisible()
  const issueTitle = await first.innerText()
  const issueSearch = page.getByRole('searchbox', { name: '问题名或文件名' })
  await issueSearch.fill('没有匹配的问题标题')
  await issueSearch.press('Enter')
  await expect(page.getByText('没有符合条件的问题')).toBeVisible()
  await issueSearch.fill('RuleSample.java')
  await issueSearch.press('Enter')
  await expect(first).toBeVisible()
  await issueSearch.fill(issueTitle)
  await issueSearch.press('Enter')
  await expect(page.locator('tbody tr button').filter({ hasNotText: issueTitle })).toHaveCount(0)
  await expect(first).toHaveText(issueTitle)
  await first.click()
  const drawer = page.getByRole('dialog', { name: '问题详情' })
  await expect(drawer.getByRole('heading', { name: '证据' })).toBeVisible()
  await drawer.getByRole('button', { name: '定位源码行' }).click()
  await expect(drawer.locator('.code-line.highlight').first()).toBeVisible()
  await selectOption(drawer, '处理状态', '已确认')
  await drawer.getByRole('button', { name: '保存状态' }).click()
  await expect(page.getByText('问题状态已更新')).toBeVisible()
  await drawer.getByRole('button', { name: '关闭此对话框' }).click()
  await selectOption(page.getByRole('main'), '问题状态', '已确认')
  await expect(page.locator('tbody tr')).toHaveCount(1)
  await page.getByRole('main').getByRole('link', { name: '查看报告' }).click()
  await expect(page.getByRole('heading', { name: '评审结论' })).toBeVisible()
  const downloadEvent = page.waitForEvent('download')
  await page.getByRole('button', { name: '导出Markdown' }).click()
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
  await page.getByRole('row').filter({ hasText: 'Java 评审样例' }).click()
  await expect(page).toHaveURL(new RegExp('/tasks/' + id + '$'))
  await page.setViewportSize({ width: 390, height: 530 })
  await expect(page.getByRole('heading', { name: '评审维度' })).toBeVisible()
  await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight))
  const table = page.locator('section').filter({ has: page.getByRole('heading', { name: '评审维度' }) }).locator('.table-scroll')
  const x = await page.evaluate(() => window.scrollY)
  await table.evaluate(el => { el.scrollLeft = 75 })
  await expect.poll(() => table.evaluate(el => el.scrollLeft)).toBeGreaterThan(0)
  expect(await page.evaluate(() => window.scrollY)).toBe(x)
  await page.getByRole('button', { name: '切换导航' }).click()
  await page.getByRole('button', { name: '退出登录' }).click()
  await expect(page.getByRole('heading', { name: '登录工作台' })).toBeVisible()
  await page.goto('/reports')
  await expect(page).toHaveURL(/\/login\?next=/)
})

test('项目列表先滚动自身，触边后滚轮继续滚动页面', async ({ page, request }) => {
  await createSession(page, request)
  await page.setViewportSize({ width: 840, height: 440 })
  await page.route('**/api/projects?**', route => route.fulfill({
    json: { code: 0, data: {
      records: Array.from({ length: 10 }, (_, index) => ({
        id: index + 1, name: `滚动测试项目 ${index + 1}`, description: '评审项目', taskCount: 0,
      })),
      total: 30,
    } },
  }))
  await page.goto('/projects')
  const list = page.getByRole('region', { name: '项目列表' })
  await expect(list).toBeVisible()
  const getScroll = () => list.evaluate(element => ({
    list: element.scrollTop,
    max: element.scrollHeight - element.clientHeight,
    page: window.scrollY,
  }))
  const wheelInside = async (delta) => {
    const bounds = await list.boundingBox()
    await page.mouse.move(bounds.x + bounds.width / 2, Math.min(415, bounds.y + 45))
    await page.mouse.wheel(0, delta)
  }

  await wheelInside(90)
  await expect.poll(async () => (await getScroll()).list).toBeGreaterThan(0)
  expect((await getScroll()).page).toBe(0)
  await list.evaluate(element => { element.scrollTop = element.scrollHeight })
  const pageBefore = (await getScroll()).page
  await wheelInside(200)
  await expect.poll(async () => (await getScroll()).page).toBeGreaterThan(pageBefore)

  await list.evaluate(element => { element.scrollTop = 0 })
  await wheelInside(-200)
  await expect.poll(async () => (await getScroll()).page).toBe(0)
  expect((await getScroll()).list).toBe(0)

  await page.mouse.move(650, 30)
  await page.mouse.wheel(0, 200)
  await expect.poll(async () => (await getScroll()).page).toBeGreaterThan(0)
  expect((await getScroll()).list).toBe(0)
})

test('ZIP 项目展示语言、排除原因和跨文件评审', async ({ page, request }) => {
  const token = await createSession(page, request)
  const projectId = await createProject(request, token, 'ZIP 检查项目')
  // 原创混合语言项目，含两个相关的 TypeScript 文件和一个忽略文件。
  const fixture = 'UEsDBBQAAAAIAAAAIQCycJVPNgAAADoAAAASAAAAc3JjL1ppcFNhbXBsZS5qYXZhKyhNyslMVkjOSSwuVojKLAhOzC3ISVWoViiASGTmlSgUZ1alamgCxYpSS0qL8hQMrBVqFWoBUEsDBBQAAAAIAAAAIQBu34QvLAAAACwAAAAKAAAAd2ViL2FwaS50c8vMLcgvKlGoVsjJT0xRqFVIK8rPVVDX0y9OLSrLTE5Vt+YCSWiYGGlacwEAUEsDBBQAAAAIAAAAIQBu1fK4MgAAADAAAAAOAAAAd2ViL3NlcnZpY2UudHNLrSjILypRSCvNSy7JzM9TyMlPTNHITLFSKC4pysxL11SoVihKLSktylPITLFWqOUCAFBLAwQUAAAACAAAACEALluZoRcAAAAVAAAADwAAAGJhY2tlbmQvbWFpbi5weUtJTVPIyM9N1dC0UihKLSktylMw5AIAUEsDBBQAAAAIAAAAIQBPy5eBHgAAABwAAAAMAAAAcGFja2FnZS5qc29uq1ZKSS1IzUtJzUvOTC1WsqpWKitNVbJSMlaqrQUAUEsDBBQAAAAIAAAAIQA+X5V6CwAAAAkAAAAKAAAALmdpdGlnbm9yZcvJT07M0Suo5AIAUEsDBBQAAAAIAAAAIQBCD98SEQAAAA8AAAAIAAAAbG9jYWwucHkrKMrMK9FQyslPTsxR0uQCAFBLAQIUABQAAAAIAAAAIQCycJVPNgAAADoAAAASAAAAAAAAAAAAAACAAQAAAABzcmMvWmlwU2FtcGxlLmphdmFQSwECFAAUAAAACAAAACEAbt+ELywAAAAsAAAACgAAAAAAAAAAAAAAgAFmAAAAd2ViL2FwaS50c1BLAQIUABQAAAAIAAAAIQBu1fK4MgAAADAAAAAOAAAAAAAAAAAAAACAAboAAAB3ZWIvc2VydmljZS50c1BLAQIUABQAAAAIAAAAIQAuW5mhFwAAABUAAAAPAAAAAAAAAAAAAACAARgBAABiYWNrZW5kL21haW4ucHlQSwECFAAUAAAACAAAACEAT8uXgR4AAAAcAAAADAAAAAAAAAAAAAAAgAFcAQAAcGFja2FnZS5qc29uUEsBAhQAFAAAAAgAAAAhAD5flXoLAAAACQAAAAoAAAAAAAAAAAAAAIABpAEAAC5naXRpZ25vcmVQSwECFAAUAAAACAAAACEAQg/fEhEAAAAPAAAACAAAAAAAAAAAAAAAgAHXAQAAbG9jYWwucHlQSwUGAAAAAAcABwCZAQAADgIAAAAA'
  await page.goto(`/review?projectId=${projectId}`)
  await page.getByText('ZIP 项目', { exact: true }).click()
  await page.locator('input[type=file]').setInputFiles({
    name: 'mixed-sample.zip', mimeType: 'application/zip', buffer: Buffer.from(fixture, 'base64'),
  })
  await expect(page.getByText(/7 个文件 · 4 个可评审/)).toBeVisible()
  await page.getByText('查看文件清单').click()
  await expect(page.getByText(/命中 .gitignore/)).toBeVisible()
  await expect(page.getByText('Java 1 · TypeScript 2 · Python 1', { exact: false })
    .or(page.getByText('Python 1 · Java 1 · TypeScript 2', { exact: false }))).toBeVisible()
  await expect(page.getByRole('button', { name: '移除 mixed-sample.zip' })).toBeVisible()
  await expect(page.getByRole('status').filter({ hasText: '上传成功' })).toBeVisible()
  if (process.env.AGENTREVIEW_REVIEW_SCREENSHOT) {
    await page.locator('.review-grid').screenshot({
      path: process.env.AGENTREVIEW_REVIEW_SCREENSHOT,
      style: '.topbar { visibility: hidden !important }',
    })
  }
  await selectOption(page, '评审范围', '指定文件')
  await expect(page.getByLabel('src/ZipSample.java')).toBeVisible()
  if (process.env.AGENTREVIEW_TEST_AI === '1') {
    const config = await request.get('/api/admin/review-mode', { headers: { Authorization: `Bearer ${token}` } })
    const mode = (await config.json()).data
    expect(mode?.aiModeAvailable).toBeTruthy()
    await selectOption(page, '评审模式', `AI 评审 · ${mode.model}`)
    await page.getByLabel('web/ 下的文件').check()
    await expect(page.getByLabel('web/api.ts')).toBeChecked()
    await expect(page.getByLabel('web/service.ts')).toBeChecked()
    await page.getByRole('button', { name: '开始评审' }).click()
    await expect(page.getByText('已完成', { exact: true })).toBeVisible({ timeout: 35_000 })
    await expect(page.locator('tbody').getByText('成功', { exact: true })).toHaveCount(5)
    if (process.env.AGENTREVIEW_EXPECT_FIXTURE_ISSUE === '1') {
      await page.getByRole('link', { name: '查看问题' }).click()
      await expect(page.getByText('Fixture finding', { exact: true })).toBeVisible()
      await expect(page.getByText('项目级 · 跨文件', { exact: true })).toBeVisible()
      await page.getByRole('button', { name: 'Fixture finding', exact: true }).click()
      await expect(page.getByText(/web\/service.ts:1/)).toBeVisible()
      await page.keyboard.press('Escape')
      await page.getByRole('main').getByRole('link', { name: '查看报告' }).click()
    } else {
      await page.getByRole('link', { name: '查看报告' }).click()
    }
    await expect(page.getByRole('heading', { name: '评审结论' })).toBeVisible()
  }
  if (process.env.AGENTREVIEW_TEST_AI !== '1') {
    const discarded = page.waitForResponse(response => response.request().method() === 'DELETE'
      && response.url().includes('/api/submissions/'))
    await page.getByRole('button', { name: '移除 mixed-sample.zip' }).click()
    await expect(page.locator('.item-burst')).toBeVisible()
    await expect(page.getByRole('button', { name: '移除 mixed-sample.zip' })).toHaveCount(0)
    expect((await discarded).ok()).toBe(true)
    await expect(page.getByRole('button', { name: '开始评审' })).toBeDisabled()
  }

})

test('多文件上传和指定文件评审，移动端可导航并保存资料', async ({ page, request }) => {
  const token = await createSession(page, request)
  const projectId = await createProject(request, token, '范围联调项目')
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto(`/review?projectId=${projectId}`)
  await page.getByText('代码文件', { exact: true }).click()
  await page.locator('input[type=file]').setInputFiles([
    { name: 'Discard.java', mimeType: 'text/plain', buffer: Buffer.from('class Discard {}') },
    { name: 'RuleSample.java', mimeType: 'text/plain', buffer: Buffer.from(code) },
    { name: 'other.py', mimeType: 'text/plain', buffer: Buffer.from('def run(): return 1') },
  ])
  await expect(page.getByText(/3 个文件 · 3 个可评审/)).toBeVisible()
  const discarded = page.waitForResponse(response => response.request().method() === 'DELETE'
    && response.url().includes('/api/submissions/'))
  await page.getByRole('button', { name: '移除 Discard.java' }).click()
  await expect(page.locator('.item-burst')).toBeVisible()
  await expect(page.getByRole('button', { name: '移除 Discard.java' })).toHaveCount(0)
  expect((await discarded).ok()).toBe(true)
  await expect(page.getByText(/2 个文件 · 2 个可评审/)).toBeVisible()
  await selectOption(page, '评审模式', '规则评审 · PMD / Checkstyle')
  await selectOption(page, '评审范围', '指定文件')
  await page.getByText('查看文件清单').click()
  await expect(page.getByText('未配置规则', { exact: false })).toBeVisible()
  await expect(page.getByRole('checkbox', { name: /other\.py/ })).toHaveCount(0)
  await page.getByRole('checkbox', { name: /RuleSample.java/ }).check()
  await page.getByRole('button', { name: '开始评审' }).click()
  await expect(page.getByText('已完成', { exact: true })).toBeVisible({ timeout: 20_000 })
  await expect(page.locator('.facts div').filter({ hasText: '评审文件' }).locator('dd')).toHaveText('1')
  await page.getByRole('button', { name: '切换导航' }).click()
  await page.getByRole('link', { name: '系统设置' }).click()
  await page.getByLabel('显示名称').fill('联调成员')
  await page.getByLabel('邮箱').fill('review-test@example.test')
  await page.getByRole('button', { name: '保存资料' }).click()
  await expect(page.getByText('个人资料已保存')).toBeVisible()
  const provider = page.getByRole('combobox', { name: '模型提供方' })
  await provider.focus()
  await provider.press('Home')
  await provider.press('ArrowDown')
  await provider.press('Enter')
  await expect(provider).toHaveText('DeepSeek')
  await page.getByLabel('模型 ID').fill('deepseek-flash')
  await page.getByLabel('API Key', { exact: true }).fill('fixture-browser-key')
  await page.getByRole('button', { name: '保存 AI 配置' }).click()
  await expect(page.getByText('评审模型已保存')).toBeVisible()
  await page.reload()
  await expect(provider).toHaveText('DeepSeek')
  await expect(page.getByLabel('模型 ID')).toHaveValue('deepseek-flash')
  await expect(page.getByLabel('API Key', { exact: true })).toHaveValue('')
  await expect(page.getByText('已保存你的 API Key。')).toBeVisible()
  await page.getByLabel('移除已保存的 API Key').check()
  await page.getByRole('button', { name: '保存 AI 配置' }).click()
  await expect(page.getByLabel('移除已保存的 API Key')).toHaveCount(0)
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
})

test('AI 评审任务可在页面取消并重试', async ({ page, request }) => {
  const token = await createSession(page, request)
  const config = await request.get('/api/admin/review-mode', { headers: { Authorization: `Bearer ${token}` } })
  const mode = (await config.json()).data
  test.skip(!mode?.aiModeAvailable || process.env.AGENTREVIEW_TEST_AI !== '1', '需启动 AI 服务并显式启用真实 GLM 测试')
  const projectId = await createProject(request, token, 'AI 任务恢复')
  await page.goto(`/review?projectId=${projectId}`)
  await page.getByLabel('源代码').fill(code)
  await selectOption(page, '评审模式', `AI 评审 · ${mode.model}`)
  await expect(page.getByText('AI 模式会将本次选定的源代码发送至 GLM 服务。')).toBeVisible()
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

test('批量删除项目在服务端确认后播放粒子并收起对应条目', async ({ page, request }) => {
  const token = await createSession(page, request)
  await createProject(request, token, '要删除的项目')
  await createProject(request, token, '要保留的项目')
  await page.goto('/projects')
  await page.getByRole('checkbox', { name: '选择项目 要删除的项目' }).check()
  await page.getByRole('button', { name: /批量删除/ }).click()
  await page.getByRole('dialog', { name: '批量删除项目' }).getByRole('button', { name: '删除', exact: true }).click()
  await expect(page.locator('.item-burst')).toBeVisible()
  await expect(page.getByRole('row').filter({ hasText: '要删除的项目' })).toHaveCount(0)
  await expect(page.getByRole('row').filter({ hasText: '要保留的项目' })).toBeVisible()
})
