// Run separately on seeded data: APP_URL=http://127.0.0.1:8081 node tests/verify-graph.mjs
import assert from 'node:assert/strict'
import { chromium, expect } from '@playwright/test'

const baseURL = process.env.APP_URL
assert.match(baseURL || '', /^http:\/\/127\.0\.0\.1:\d+$/, 'Set APP_URL to the local test server')
const views = [
  [390, 844, 3, 'touch'], [390, 844, 1, 'mouse'], [768, 1024, 2, 'touch'],
  [1366, 768, 1, 'mouse'], [1440, 900, 1, 'mouse'],
]

// Measure the canvas rather than inferring coordinates from the same layout code under test.
function recordDrawing() {
  window.drawing = { arc: [], fillText: [] }
  for (const method of ['arc', 'fillText']) {
    const draw = CanvasRenderingContext2D.prototype[method]
    CanvasRenderingContext2D.prototype[method] = function (...args) {
      const result = draw.apply(this, args)
      if (!this.canvas.closest('.graph-chart')) return result
      const i = method === 'arc' ? 0 : 1
      const point = this.getTransform().transformPoint(new DOMPoint(args[i], args[i + 1]))
      const rect = this.canvas.getBoundingClientRect()
      window.drawing[method].push({
        x: point.x * rect.width / this.canvas.width,
        y: point.y * rect.height / this.canvas.height,
        text: method === 'fillText' ? args[0] : undefined,
      })
      return result
    }
  }
}

async function openGraph(context, plan, measure = false) {
  const page = await context.newPage()
  if (measure) await page.addInitScript(recordDrawing)
  await page.goto('/')
  await expect(page.locator('.stats b').first()).toHaveText(/\d+/)
  await page.getByLabel('培养方案专业', { exact:true }).selectOption(plan.major)
  await page.getByRole('button', { name:'数据管理 Source data' }).click()
  await page.getByLabel('数据版本', { exact:true }).selectOption(plan.id)
  await page.getByRole('button', { name:'先修关系 Dependencies' }).click()
  await expect(page.getByLabel('关系图版本', { exact:true })).toHaveValue(plan.id)
  const canvas = page.locator('.graph-chart canvas')
  await canvas.waitFor()
  await page.evaluate(async () => {
    await document.fonts.ready
    await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)))
  })
  return { page, canvas }
}

async function checkView(plan, courses, [width, height, deviceScaleFactor, input]) {
  const touch = input === 'touch'
  const context = await browser.newContext({
    baseURL, viewport: {width, height}, deviceScaleFactor, hasTouch: touch, isMobile: touch,
  })
  try {
    const sample = await openGraph(context, plan, true)
    const box = await sample.canvas.boundingBox()
    const { points, labels } = await sample.page.evaluate(n => ({
      points: window.drawing.arc.slice(-n), labels: window.drawing.fillText.slice(-n),
    }), courses.length)
    await sample.page.close()
    for (const [i, course] of courses.entries()) {
      const p = points[i], label = labels[i]
      const key = [plan.id, width, input, course.id].join(' ')
      assert.ok(course.name.startsWith(label.text.replace(/…$/, '')), key)
      assert.ok(Math.abs(p.x - label.x) < 1 && Math.abs(p.y - label.y) < 40, key)
      // An untouched page per click keeps hover and previous selections out of the measurement.
      const { page, canvas } = await openGraph(context, plan)
      const ids = []
      page.on('request', r => {
        if (r.url().includes('/api/impact/')) ids.push(r.url().split('/').pop())
      })
      const position = await canvas.evaluate((el, point) => {
        const area = el.closest('.graph-viewport')
        area.scrollIntoView({ block:'center' })
        area.scrollTo(point.x - area.clientWidth / 2, point.y - area.clientHeight / 2)
        const rect = el.getBoundingClientRect()
        const x = rect.left + point.x, y = rect.top + point.y
        return { x, y, width:rect.width, height:rect.height, visible:document.elementFromPoint(x, y) === el }
      }, p)
      assert.ok(position.visible && position.width === box.width && position.height === box.height, key)
      if (touch) await page.touchscreen.tap(position.x, position.y)
      else await page.mouse.click(position.x, position.y)
      await expect(page.locator('.impact-panel h2'), key).toHaveText(course.name)
      assert.deepEqual(ids, [course.id], key)
      await page.close()
    }
    console.log(plan.id, width, input, courses.length, 'passed')
  } finally {
    await context.close()
  }
}

const response = await fetch(baseURL + '/api/workspace')
assert.ok(response.ok)
const data = await response.json()
const linked = new Set(data.prerequisites.filter(p => p.enabled && p.fromId && p.toId).flatMap(p => [p.fromId, p.toId]))
const jobs = []
for (const plan of data.plans) {
  const nodes = data.courses.filter(c => c.planId === plan.id && linked.has(c.id))
  if (nodes.length) for (const view of views) jobs.push([plan, nodes, view])
}
assert.equal(jobs.reduce((total, [,nodes]) => total + nodes.length, 0), 140 * views.length, 'Use fresh sample data')
const browser = await chromium.launch(process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH
  ? { executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH } : { channel:'msedge' })
try {
  await Promise.all(Array.from({ length:4 }, async () => {
    while (jobs.length) await checkView(...jobs.shift())
  }))
  console.log('PASS:', linked.size, 'courses ×', views.length, 'views')
} finally {
  await browser.close()
}
