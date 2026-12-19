import { randomUUID } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import { mkdtemp, rm, writeFile } from 'node:fs/promises'
import { basename, join } from 'node:path'
import { expect, test } from '@playwright/test'

test('显示修改和删除所涉及的声明及测试推荐依据', async ({ page, request }) => {
  const root = process.env.CHANGE_REPOSITORY_ROOT
  test.skip(!root, '需为 Python 和 Playwright 配置同一 CHANGE_REPOSITORY_ROOT')
  const repo = await mkdtemp(join(root, 'change-impact-'))
  const name = basename(repo)
  const git = (...args) => execFileSync('git', ['-C', repo, ...args], { encoding: 'utf8' }).trim()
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
    await page.getByLabel('基准提交').selectOption(base)
    await page.getByLabel('目标提交').selectOption(target)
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
      const riskReport = page.locator('section').filter({ has: page.getByRole('heading', { name: '变更风险报告' }) })
      await expect(riskReport.getByText('风险等级 高')).toBeVisible({ timeout: 25_000 })
      await expect(riskReport.getByRole('heading', { name: /返回值契约变化/ })).toHaveCount(1)
      await expect(riskReport.getByText('service.py:3', { exact: true })).toBeVisible()
      await expect(riskReport.getByText('return 42', { exact: true })).toBeVisible()
      await expect(riskReport.getByText(/功能缺陷、安全风险、性能问题、代码质量/)).toBeVisible()

      const other = { ...credentials, username: `t${randomUUID().replaceAll('-', '').slice(0, 12)}` }
      expect((await request.post('/api/auth/register', { data: other })).ok()).toBeTruthy()
      const { data: otherLogin } = await (await request.post('/api/auth/login', { data: other })).json()
      const forbidden = await request.post('/api/change-impact/report-status', {
        headers: { Authorization: `Bearer ${otherLogin.token}` }, data: { job },
      })
      expect(forbidden.status()).toBe(404)
    }
  } finally {
    await rm(repo, { recursive: true, force: true })
  }
})
