import { randomUUID } from 'node:crypto'
import { execFileSync } from 'node:child_process'
import { mkdtemp, rm, writeFile } from 'node:fs/promises'
import { basename, join } from 'node:path'
import { expect, test } from '@playwright/test'

test('导入 Git 仓库后展示两个提交的行级差异和影响路径', async ({ page, request }) => {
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
    await writeFile(join(repo, 'service.py'), 'answer = 41\n')
    await writeFile(join(repo, 'client.py'), '\nimport service\n')
    git('add', '.')
    git('commit', '-qm', 'base fixture')
    const base = git('rev-parse', 'HEAD')
    await writeFile(join(repo, 'service.py'), 'answer = 42\n')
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
    await expect(page.getByText('client.py:2', { exact: true })).toHaveCount(2)
    await page.getByRole('button', { name: /service\.py/ }).click()
    await expect(page.getByRole('row', { name: /1.*answer = 41/ })).toBeVisible()
    await expect(page.getByRole('row', { name: /1.*answer = 42/ })).toBeVisible()
  } finally {
    await rm(repo, { recursive: true, force: true })
  }
})
