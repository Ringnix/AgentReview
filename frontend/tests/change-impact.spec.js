import { randomUUID } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises'
import { basename, join } from 'node:path'
import { expect, test } from '@playwright/test'

test('显示修改和删除所涉及的声明及测试推荐依据', async ({ page, request }) => {
  const root = process.env.CHANGE_REPOSITORY_ROOT
  test.skip(!root, '需为 Python 和 Playwright 配置同一 CHANGE_REPOSITORY_ROOT')
  const repo = await mkdtemp(join(root, 'change-impact-'))
  const name = basename(repo)
  const git = (...args) => execFileSync('git', ['-C', repo, ...args], { encoding: 'utf8' }).trim()
  async function downloadMarkdown(button, filename) {
    const [download] = await Promise.all([page.waitForEvent('download'), button.click()])
    expect(download.suggestedFilename()).toMatch(filename)
    return readFile(await download.path(), 'utf8')
  }
  try {
    git('init', '-q')
    git('config', 'user.email', 'fixture@example.test')
    git('config', 'user.name', 'Fixture')
    git('config', 'commit.gpgsign', 'false')
    await writeFile(join(repo, 'service.py'), 'class Service:\n    def answer(self):\n        return 41\n')
    await writeFile(join(repo, 'client.py'), '\nimport service\n')
    await writeFile(join(repo, 'test_client.py'), 'import client\n')
    await writeFile(join(repo, 'obsolete.py'), 'def removed():\n    return 10\n')
    await writeFile(join(repo, 'test_obsolete.py'), 'import obsolete\n')
    await writeFile(join(repo, 'test_unrelated.py'), 'def test_unrelated():\n    pass\n')
    git('add', '.')
    git('commit', '-qm', 'base fixture')
    const base = git('rev-parse', 'HEAD')
    await writeFile(join(repo, 'service.py'), 'class Service:\n    def answer(self):\n        return 42\n')
    git('rm', 'obsolete.py')
    git('commit', '-qam', 'target fixture')
    const target = git('rev-parse', 'HEAD')

    const endpoint = '/api/change-impact/import'
    expect((await request.post(endpoint, { data: { repository: name } })).status()).toBe(401)
    const credentials = { username: `t${randomUUID().replaceAll('-', '').slice(0, 12)}`, password: 'Review-test-25!' }
    expect((await request.post('/api/auth/register', { data: credentials })).ok()).toBeTruthy()
    const login = await request.post('/api/auth/login', { data: credentials })
    expect(login.ok()).toBeTruthy()
    const { data } = await login.json()
    const denied = await request.post(endpoint, {
      headers: { Authorization: `Bearer ${data.token}` },
      data: { repository: '../outside' },
    })
    expect(denied.status()).toBe(400)
    await page.addInitScript(value => sessionStorage.setItem('agentreview.session', value), data.token)
    await page.goto('/')
    await page.getByRole('navigation', { name: '主导航' }).getByRole('link', { name: '变更影响' }).click()
    await page.getByLabel('仓库目录名').fill(name)
    await page.getByRole('button', { name: '导入仓库' }).click()
    await expect(page.getByText('本地分支（1）')).toBeVisible()
    await page.getByRole('combobox', { name: '基准提交' }).selectOption(base)
    await page.getByRole('combobox', { name: '目标提交' }).selectOption(target)
    await page.getByRole('button', { name: '分析变更' }).click()
    const recommendations = page.locator('section').filter({ has: page.getByRole('heading', { name: '推荐测试' }) })
    await expect(recommendations.getByText('client.py:2', { exact: true })).toHaveCount(2)
    await expect(recommendations.getByText('test_client.py', { exact: true })).toHaveCount(2)
    await expect(recommendations.getByText('test_obsolete.py', { exact: true })).toHaveCount(1)
    await expect(recommendations.getByText('test_unrelated.py', { exact: true })).toHaveCount(0)
    await recommendations.getByRole('listitem').filter({ hasText: 'test_client.py' }).first()
      .getByRole('button', { name: '查看起点差异' }).click()
    await expect(page.getByRole('row', { name: /3.*return 41.*Service\.answer/ })).toBeVisible()
    await expect(page.getByRole('row', { name: /3.*return 42.*Service\.answer/ })).toBeVisible()
    await recommendations.getByRole('listitem').filter({ hasText: 'test_obsolete.py' })
      .getByRole('button', { name: '查看起点差异' }).click()
    await expect(page.getByRole('row', { name: /2.*return 10.*removed/ })).toBeVisible()
    if (process.env.AGENTREVIEW_TEST_CHANGE_REPORT === '1') {
      const started = page.waitForResponse(response => new URL(response.url()).pathname === '/api/change-impact/report')
      await page.getByRole('button', { name: '生成风险报告' }).click()
      const reportResponse = await started
      expect(reportResponse.ok()).toBeTruthy()
      const { data: { job } } = await reportResponse.json()
      const riskReport = page.getByRole('region', { name: '变更风险报告', exact: true })
      await expect(riskReport.getByText('风险等级 高')).toBeVisible({ timeout: 25_000 })
      await expect(riskReport.getByRole('heading', { name: /返回值契约变化/ })).toHaveCount(1)
      const firstFinding = riskReport.getByRole('article').filter({ hasText: '返回值契约变化' })
      await expect(firstFinding.getByText('service.py:3', { exact: true })).toBeVisible()
      await expect(firstFinding.getByText('return 42', { exact: true })).toBeVisible()
      await expect(firstFinding.getByText(/功能缺陷、安全风险、性能问题、代码质量、变更影响、测试影响/)).toBeVisible()
      const singleFile = `change-risk-report-${job}.md`
      const single = await downloadMarkdown(riskReport.getByRole('button', { name: '导出报告' }), singleFile)
      for (const value of [name, base, target, '整体风险等级** 高', '旧调用方依赖返回值 42。', 'service.py:3', '        return 42']) {
        expect(single).toContain(value)
      }

      await writeFile(join(repo, 'service.py'), '\n\nclass Service:\n    def answer(self):\n        return 43\n')
      git('commit', '-qam', 'follow-up fixture')
      const followUp = git('rev-parse', 'HEAD')
      await page.getByRole('button', { name: '导入仓库' }).click()
      await page.getByRole('combobox', { name: '基准提交' }).selectOption(target)
      await page.getByRole('combobox', { name: '目标提交' }).selectOption(followUp)
      await page.getByRole('button', { name: '分析变更' }).click()
      await page.getByRole('button', { name: '生成风险报告' }).click()
      await expect(riskReport.getByText('风险等级 中')).toBeVisible({ timeout: 25_000 })

      const other = { ...credentials, username: `t${randomUUID().replaceAll('-', '').slice(0, 12)}` }
      expect((await request.post('/api/auth/register', { data: other })).ok()).toBeTruthy()
      const { data: otherLogin } = await (await request.post('/api/auth/login', { data: other })).json()
      const forbidden = await request.post('/api/change-impact/report-status', {
        headers: { Authorization: `Bearer ${otherLogin.token}` }, data: { job },
      })
      expect(forbidden.status()).toBe(404)
      const otherHeaders = { Authorization: `Bearer ${otherLogin.token}` }
      const privateReport = await request.get(`/api/change-impact/reports/${job}`, { headers: otherHeaders })
      expect(privateReport.status()).toBe(404)
      const privateHistory = await request.get('/api/change-impact/reports', {
        headers: otherHeaders, params: { repository: name, base, target },
      })
      expect(privateHistory.ok()).toBeTruthy()
      expect((await privateHistory.json()).data.items).toEqual([])

      // History is a saved snapshot and remains available without the original repository.
      await rm(repo, { recursive: true, force: true })
      await page.reload()
      const history = page.getByRole('region', { name: '变更风险报告历史' })
      const searchHistory = async () => {
        const listing = page.waitForResponse(response => {
          const url = new URL(response.url())
          return url.pathname === '/api/change-impact/reports' && url.searchParams.has('repository')
        })
        await history.getByRole('button', { name: '查询历史' }).click()
        expect((await listing).ok()).toBeTruthy()
      }
      await history.getByLabel('历史仓库').fill(name)
      await history.getByLabel('历史基准提交').fill(base.slice(0, 8).toUpperCase())
      await history.getByLabel('历史目标提交').fill(target.slice(0, 8))
      await searchHistory()
      const row = history.getByRole('row').filter({ hasText: name })
      await expect(row).toHaveCount(1)
      await expect(row.getByText('高', { exact: true })).toBeVisible()
      await row.getByRole('button', { name: '查看报告' }).click()
      const saved = history.getByRole('article').filter({ hasText: '返回值契约变化' })
      await expect(saved.getByText('return 42', { exact: true })).toBeVisible()
      await expect(saved.getByText('service.py:3', { exact: true })).toBeVisible()
      expect(await downloadMarkdown(history.getByRole('button', { name: '导出报告' }), singleFile)).toBe(single)

      await row.getByRole('checkbox').check()
      await history.getByLabel('历史基准提交').fill(target.slice(0, 8))
      await history.getByLabel('历史目标提交').fill(followUp.slice(0, 8))
      await searchHistory()
      await history.getByRole('row').filter({ hasText: followUp.slice(0, 12) }).getByRole('checkbox').check()
      await history.getByRole('button', { name: '对比报告', exact: true }).click()
      const comparison = history.getByRole('region', { name: /报告对比结果/ })
      await expect(comparison.getByRole('heading', { name: '新增问题（1）' })).toBeVisible()
      await expect(comparison.getByRole('heading', { name: '消失问题（1）' })).toBeVisible()
      await expect(comparison.getByRole('heading', { name: '风险等级变化（1）' })).toBeVisible()
      const disappeared = comparison.locator('details').filter({ hasText: '旧版调用约束 · 低' })
      await disappeared.locator('summary').click()
      await expect(disappeared.getByText('return 42', { exact: true })).toBeVisible()
      const added = comparison.locator('details').filter({ hasText: '新版默认值 · 低' })
      await added.locator('summary').click()
      await expect(added.getByText('return 43', { exact: true })).toBeVisible()
      const changed = comparison.locator('details').filter({ hasText: '返回值契约变化 · 高 → 中' })
      await changed.locator('summary').click()
      await expect(changed.getByText(/判断依据：旧调用方依赖返回值 42/)).toBeVisible()
      await expect(changed.getByText(/判断依据：兼容路径需要核对返回值 43/)).toBeVisible()
      await expect(changed.getByText('service.py:3', { exact: true })).toBeVisible()
      await expect(changed.getByText('service.py:5', { exact: true })).toBeVisible()
      const comparisonFile = await downloadMarkdown(comparison.getByRole('button', { name: '导出对比结果' }),
        new RegExp(`^change-risk-comparison-${job}-[a-f0-9]{32}\\.md$`))
      for (const value of [name, base, target, followUp, '新增问题（1）', '消失问题（1）',
        '返回值契约变化 · 高 → 中', '旧调用方依赖返回值 42。', '兼容路径需要核对返回值 43。',
        'service.py:3', 'service.py:5', '        return 42', '        return 43']) {
        expect(comparisonFile).toContain(value)
      }
      await history.getByRole('button', { name: '交换顺序' }).click()
      await history.getByRole('button', { name: '对比报告', exact: true }).click()
      await expect(comparison.getByText('返回值契约变化 · 中 → 高', { exact: true })).toBeVisible()
      const swapped = await downloadMarkdown(comparison.getByRole('button', { name: '导出对比结果' }),
        new RegExp(`^change-risk-comparison-[a-f0-9]{32}-${job}\\.md$`))
      expect(swapped).toContain('返回值契约变化 · 中 → 高')

      await history.getByLabel('历史仓库').fill(name + '-other')
      await searchHistory()
      await expect(history.getByText('没有符合条件的历史报告。')).toBeVisible()
      await history.getByLabel('历史仓库').fill(name)
      await history.getByLabel('历史目标提交').fill(base)
      await searchHistory()
      await expect(history.getByText('没有符合条件的历史报告。')).toBeVisible()
    }
  } finally {
    await rm(repo, { recursive: true, force: true })
  }
})
