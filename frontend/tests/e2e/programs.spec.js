import { test, expect } from '@playwright/test'

test('electronic information versions can be compared and used as revision bases', async ({ page, request }) => {
  await page.goto('/')
  const major = page.getByLabel('培养方案专业')
  await expect(major).toHaveValue('计算机科学与技术')
  await major.selectOption('电子信息科学与技术')
  await expect(page.locator('.plan-card')).toHaveCount(2)
  await expect(page.locator('.plan-card').first()).toContainText('毕业学分要求 166')
  await expect(page.locator('.plan-card').last()).toContainText('毕业学分要求 169.5')

  await page.getByRole('button', { name: '版本差异 Version changes' }).click()
  await expect(page.getByRole('columnheader', { name: '2024版' })).toBeVisible()
  await page.getByLabel('变更搜索').fill('劳动教育')
  await expect(page.getByText('劳动教育实践', { exact: true })).toBeVisible()
  await page.getByRole('button', { name: '先修关系 Dependencies' }).click()
  await expect(page.getByLabel('关系图版本').locator('option')).toHaveCount(2)
  await expect(page.getByLabel('关系图版本')).toHaveValue('EIS-2024')

  await page.getByRole('button', { name: '课程试调表 Interactive planner' }).click()
  await expect(page.getByLabel('试调版本')).toHaveValue('EIS-2024')
  await expect(page.getByLabel('调整课程').locator('option[value="EIS-2024-EI007A"]')).toHaveCount(1)
  await page.getByRole('button', { name: '学期学分 Credit comparison' }).click()
  await expect(page.locator('.credit-plan')).toHaveCount(2)
  await expect(page.locator('[data-plan="EIS-2024"].credit-plan')).toContainText('天线方向选修')

  await page.getByRole('button', { name: '培养方案修订 Revision' }).click()
  await expect(page.getByLabel('修订基线')).toHaveValue('plan:EIS-2024')
  const draftName = `电子信息修订验收 ${Date.now()}`
  await page.getByLabel('修订方案名称').fill(draftName)
  await page.getByRole('button', { name: '创建修订草稿' }).click()
  await expect(page.getByText('基线为 电子信息科学与技术 2024版', { exact: false })).toBeVisible()
  await expect(page.getByRole('link', { name: '导出修订对比报告' })).toBeVisible()

  await page.getByRole('button', { name: '分析概览 Overview' }).click()
  await major.selectOption('计算机科学与技术')
  await expect(page.locator('.plan-card').last()).toContainText('毕业学分要求 161')
  const response = await request.post('/api/analysis', { data: {
    oldPlanId: '2022', newPlanId: 'EIS-2024', oldSelectedIds: [], newSelectedIds: [],
    semesterOverrides: {}, allowSameSemesterHalves: true
  } })
  expect(response.status()).toBe(400)
})

test('automation college exposes comparison, source-only and single-version plans', async ({ page }) => {
  await page.goto('/')
  const major = page.getByLabel('培养方案专业')
  await major.selectOption('机器人工程')
  await expect(page.locator('.plan-card')).toHaveCount(2)
  await page.getByRole('button', { name: '版本差异 Version changes' }).click()
  await page.getByLabel('变更搜索').fill('机器人操作系统基础')
  await expect(page.getByText('学分调整', { exact: true })).toBeVisible()
  await page.getByRole('button', { name: '先修关系 Dependencies' }).click()
  await expect(page.getByLabel('关系图版本')).toHaveValue('ROB-2020')
  await expect(page.getByText(/100 条已绑定关系/)).toBeVisible()

  await major.selectOption('电气工程及其自动化')
  await page.getByRole('button', { name: '版本差异 Version changes' }).click()
  await expect(page.getByText('当前只有一个版本具备课程数据')).toBeVisible()
  await page.getByRole('button', { name: '查看课程数据' }).click()
  await page.getByLabel('数据版本').selectOption('ELE-2020')
  await expect(page.getByText(/当前版本暂无课程数据。附件仅有方案正文/)).toBeVisible()
  await page.getByRole('button', { name: '学期学分 Credit comparison' }).click()
  await expect(page.locator('tr[data-plan="ELE-2020"] .credit-assigned')).toHaveText('—')
  await expect(page.locator('tr[data-plan="ELE-2018"] .credit-assigned')).not.toHaveText('—')

  await major.selectOption('测控技术与仪器')
  await page.getByRole('button', { name: '课程试调表 Interactive planner' }).click()
  await expect(page.getByLabel('试调版本')).toHaveValue('MET-2018')
  await page.getByRole('button', { name: '培养方案修订 Revision' }).click()
  await expect(page.getByLabel('修订基线')).toHaveValue('plan:MET-2018')
  await expect(page.getByLabel('修订基线').locator('option[value="plan:ELE-2020"]')).toHaveCount(0)
})
