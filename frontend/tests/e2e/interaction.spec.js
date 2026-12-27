import { test, expect } from '@playwright/test'

const button = (page, name) => page.getByRole('button', { name, exact: true })
const field = (page, name) => page.getByLabel(name, { exact: true })

test('narrow graph opens the course under the circle and supports a keyboard alternative', async ({ browser, baseURL }) => {
  const page = await browser.newPage({
    baseURL, viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true, deviceScaleFactor: 3,
  })
  try {
    // Locate the second first-semester circle from the actual canvas drawing, before tapping it.
    await page.addInitScript(() => {
      const arc = CanvasRenderingContext2D.prototype.arc
      window.points = []
      CanvasRenderingContext2D.prototype.arc = function (...args) {
        if (this.canvas.closest('.graph-chart')) {
          const point = this.getTransform().transformPoint(new DOMPoint(args[0], args[1]))
          window.points.push({ x: point.x / devicePixelRatio, y: point.y / devicePixelRatio })
        }
        return arc.apply(this, args)
      }
    })
    await page.goto('/')
    await expect(page.locator('.stats b').first()).toHaveText('83')
    await button(page, '先修关系 Dependencies').click()
    const canvas = page.locator('.graph-chart canvas')
    await canvas.waitFor()
    await page.locator('.graph-viewport').scrollIntoViewIfNeeded()
    const first = await page.evaluate(() => window.points.slice(-27).sort((a,b) => a.x - b.x || a.y - b.y))
    expect(first[1].y - first[0].y).toBeGreaterThanOrEqual(44)
    const query = page.waitForRequest(r => r.url().includes('/api/impact/'))
    await canvas.tap({ position: first[1] })
    expect((await query).url()).toMatch(/\/api\/impact\/2026-C042$/)
    await expect(page.locator('.impact-panel h2')).toHaveText('C语言程序设计A')
    await expect(page.locator('.impact-panel')).toBeFocused()
    await button(page, '关闭影响分析').click()
    const search = field(page, '搜索图中课程')
    await search.fill('  Ｃ语言  ')
    await expect(page.locator('.graph-list button')).toHaveCount(1)
    await search.press('Enter')
    await expect(page.locator('.impact-panel h2')).toHaveText('C语言程序设计A')
  } finally {
    await page.close()
  }
})

test('dialog retains unsaved edits, contains focus and returns to the trigger', async ({ page }) => {
  await page.goto('/')
  await button(page, '课程对应 Course mapping').click()
  const edit = page.locator('.vertical-actions').first().getByText('编辑', { exact:true })
  await edit.click()
  const dialog = page.getByRole('dialog')
  await expect(field(page, '编辑对应类型')).toBeFocused()
  await field(page, '修订备注').fill('保留此次修改')
  for (const attempt of [() => page.mouse.click(4,4), () => page.keyboard.press('Escape'), () => button(page, '取消').click()]) {
    const prompt = page.waitForEvent('dialog').then(async d => {
      expect(d.message()).toContain('未保存')
      await d.dismiss()
    })
    await attempt()
    await prompt
    await expect(field(page, '修订备注')).toHaveValue('保留此次修改')
  }
  const last = button(page, '保存并保留历史')
  await last.focus()
  await page.keyboard.press('Tab')
  await expect(button(dialog, '关闭')).toBeFocused()
  await page.keyboard.press('Shift+Tab')
  await expect(last).toBeFocused()
  page.once('dialog', d => d.accept())
  await page.keyboard.press('Escape')
  await expect(dialog).toHaveCount(0)
  await expect(edit).toBeFocused()
  await button(page, '课程试调表 Interactive planner').click()
  const add = button(page, '录入上课时间 / 添加重修')
  await add.click()
  await expect(field(page, '时间记录课程')).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(add).toBeFocused()
})

test('trial filters, sticky actions and repair results agree on a small screen', async ({ page }) => {
  await page.setViewportSize({ width:390, height:844 })
  await page.goto('/')
  await button(page, '课程试调表 Interactive planner').click()
  const nav = page.locator('nav button')
  await expect(nav).toHaveCount(8)
  expect(await nav.evaluateAll(list => list.every(el => {
    const r = el.getBoundingClientRect()
    return r.left >= 0 && r.right <= innerWidth && r.height >= 44
  }))).toBe(true)
  const filter = field(page, '试调表课程搜索')
  const picker = field(page, '调整课程')
  await filter.fill('　ｃｓ００２ａ  ')
  await expect(page.locator('.course-card')).toHaveCount(1)
  await expect(picker.locator('option:not([value=""])')).toHaveCount(1)
  await expect(field(page, '按名称或代码筛选课程')).toHaveValue('　ｃｓ００２ａ  ')
  await picker.selectOption('2026-C042')
  await field(page,'目标学期').selectOption('2')
  await field(page,'目标行课时间').selectOption('FIRST')
  await button(page,'应用试调').click()
  const generate = button(page, '生成修复建议')
  await expect(generate).toBeEnabled()
  const gap = (await generate.boundingBox()).y - (await button(page,'应用试调').boundingBox()).y
  expect(Math.abs(gap)).toBeLessThan(440)
  await page.locator('.planner-metrics button').nth(1).click()
  await expect(field(page, '试调检查结果类型')).toHaveValue('introduced')
  await expect(page.locator('#trial-findings')).toBeFocused()
  await expect(generate).toBeInViewport({ ratio: 1 })
  await generate.click()
  await expect(page.locator('.repair-card')).toHaveCount(3)
  await page.locator('.repair-panel button[aria-expanded]').click()
  await expect(page.locator('.repair-card')).toHaveCount(6)
  await button(page,'采用候选 1').click()
  const result = page.locator('.repair-result')
  await expect(result).toContainText('新增问题 1 → 0')
  await expect(result).toContainText('规则冲突 2 → 1')
  await expect(result).toBeInViewport({ ratio: 1 })
  await button(page, '查看剩余冲突').click()
  await expect(page.locator('#trial-findings .finding')).toHaveCount(1)
  await button(page,'保存方案').click()
  await expect(field(page,'试调方案名称')).toBeFocused()
  await button(page,'调整位置').click()
  await button(page,'撤销全部试调').click()
  await expect(result).toHaveCount(0)
  await filter.fill('')
  await field(page,'定位学期').selectOption('8')
  await expect(page.locator('.semester-column header').last()).toBeInViewport()
})

test('searching by code works throughout, and semester edits normalize before saving', async ({ page, request }) => {
  await page.setViewportSize({ width:390, height:844 })
  await page.goto('/')
  for (const [name, search] of [
    ['课程对应 Course mapping', '对应组搜索'], ['版本差异 Version changes', '变更搜索'], ['数据管理 Source data', '数据搜索'],
  ]) {
    await button(page, name).click()
    for (const query of ['  Ｃ语言  ', '　ｃｓ００２Ａ　']) {
      await field(page,search).fill(query)
      await expect(page.locator('tbody tr').first()).toContainText('C语言程序设计A')
    }
    const action = page.locator('.row-actions button').first()
    const box = await action.boundingBox()
    expect(box.height).toBeGreaterThanOrEqual(44)
    expect(box.width).toBeGreaterThanOrEqual(44)
    expect(box.x + box.width).toBeLessThanOrEqual(390)
  }
  await field(page,'数据搜索').fill('CS121A')
  const workspace = async () => (await request.get('/api/workspace')).json()
  const original = (await workspace()).courses.find(c => c.id === '2026-C066')
  const edit = page.locator('tbody tr').filter({ hasText: original.id }).getByText('编辑', { exact:true })
  await edit.click()
  const input = field(page,'原文开课学期')
  await input.fill('8-7')
  await button(page,'保存并重新分析').click()
  await expect(page.getByRole('dialog').getByRole('alert')).toContainText('从小到大')
  await expect(input).toHaveValue('8-7')
  await input.fill('７ － ８')
  await expect(page.locator('#semester-help')).toContainText('7-8')
  const response = page.waitForResponse(r => r.url().endsWith('/courses/2026-C066'))
  await button(page,'保存并重新分析').click()
  expect((await response).request().postDataJSON().semester).toBe('7-8')
  await expect(page.getByRole('dialog')).toHaveCount(0)
  expect((await workspace()).courses.find(c => c.id === original.id)).toEqual(original)
})
