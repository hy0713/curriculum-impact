import { test, expect } from '@playwright/test'

test('teacher edits a revision draft, finalizes it and downloads a comparison', async ({ page, request }) => {
  const prefix = `修订验收 ${Date.now()}`
  const base = await (await request.post('/api/revisions', { data: { name: prefix, planId: '2026' } })).json()
  const fixtureCourse = (id, name, semester) => ({
    id, name, semester, planId: '2026', code: '', credits: 2, period: 'FIRST',
    selectionGroup: 'REQUIRED', module: '', included: true, creditSemester: null,
    source: '验收样例', sourcePage: 0, note: ''
  })
  const draft = {
    courses: [fixtureCourse('TEST_MOVE', '测试拖动课程', '1'), fixtureCourse('TEST_REMOVE', '测试删除课程', '2')],
    prerequisites: [], selectedIds: [], allowSameSemesterHalves: true
  }
  const saved = await request.put(`/api/revisions/${base.entry.id}`, { data: { editVersion: base.entry.editVersion, draft } })
  expect(saved.ok()).toBe(true)
  const version = (await saved.json()).entry.editVersion
  expect((await request.post(`/api/revisions/${base.entry.id}/finalize`, {
    data: { editVersion: version, acknowledged: true }
  })).ok()).toBe(true)

  await page.goto('/')
  await page.getByRole('button', { name: '培养方案修订 Revision' }).click()
  await page.getByLabel('修订基线').selectOption(`revision:${base.entry.id}`)
  await page.getByLabel('修订方案名称').fill(`${prefix}新版`)
  await page.getByRole('button', { name: '创建修订草稿' }).click()
  const board = page.locator('.revision-board')
  await expect(board.getByRole('button', { name: /测试拖动课程/ })).toBeVisible()
  await board.getByRole('button', { name: /测试拖动课程/ })
    .dragTo(board.locator('.semester-column').nth(2).locator('.schedule-lane').first())
  await expect(board.locator('.semester-column').nth(2)).toContainText('测试拖动课程')
  await board.getByLabel('调整课程').selectOption('TEST_REMOVE')
  page.once('dialog', dialog => dialog.accept())
  await board.getByRole('button', { name: '删除课程', exact: true }).click()
  await expect(board.getByRole('button', { name: /测试删除课程/ })).toHaveCount(0)
  await board.getByRole('button', { name: '新增课程', exact: true }).click()
  const form = page.getByRole('dialog', { name: '修订课程' })
  await form.getByLabel('课程名称').fill('测试新增课程')
  await form.getByRole('button', { name: '保存课程并校验' }).click()
  await expect(form).toHaveCount(0)
  await expect(page.getByText('课程变更（3）')).toBeVisible()

  await page.getByLabel('我已复核待核实项和学分提示').check()
  page.once('dialog', dialog => dialog.accept())
  await page.getByRole('button', { name: '确认定版' }).click()
  await expect(page.getByText('本版已锁定')).toBeVisible()
  await expect(board.getByRole('button', { name: '新增课程', exact: true })).toHaveCount(0)
  const report = page.getByRole('link', { name: '导出修订对比报告' })
  const body = await (await request.get(await report.getAttribute('href'))).text()
  for (const value of ['测试拖动课程', '测试删除课程', '测试新增课程', '已定版', '开课学期']) expect(body).toContain(value)
  const download = page.waitForEvent('download')
  await report.click()
  expect((await download).suggestedFilename()).toBe('curriculum-revision.html')
})
