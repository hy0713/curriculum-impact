import {test,expect} from '@playwright/test'
test('loading a saved trial already matching revised source shows zero actual adjustments',async({page,request})=>{
  const workspace=await (await request.get('/api/workspace')).json(),c=workspace.courses.find(x=>x.planId==='2026'&&x.name==='C语言程序设计A')
  const r={planId:'2026',moves:[{courseId:c.id,semester:'2',period:'FIRST'}],selectedIds:[],semesterOverrides:{},allowSameSemesterHalves:true,timetable:[]}
  const saved=await (await request.post('/api/scenarios',{data:{name:'第三轮旧试调归零',request:r}})).json()
  try{
    expect((await request.put(`/api/courses/${c.id}`,{data:{...c,semester:'2',period:'FIRST',creditSemester:null}})).ok()).toBe(true)
    await page.goto('/');await page.getByRole('button',{name:'课程试调表 Interactive planner'}).click()
    await page.locator('.scenario-list article').filter({hasText:'第三轮旧试调归零'}).getByRole('button',{name:'载入',exact:true}).click()
    await expect(page.locator('.planner-metrics article').first().locator('strong')).toHaveText('0')
    await page.locator('.comparison-choices').getByLabel('第三轮旧试调归零',{exact:true}).check()
    await page.getByRole('button',{name:'并排比较所选方案'}).click()
    await expect(page.locator('.comparison-table tbody tr').first().locator('td')).toHaveText(['0','0'])
    await expect(page.locator('[role=alert]')).toHaveCount(0)
    const persisted=(await (await request.get('/api/scenarios')).json()).find(x=>x.id===saved.id)
    expect(JSON.parse(persisted.payload).moves).toHaveLength(1)
  }finally{
    expect((await request.put(`/api/courses/${c.id}`,{data:c})).ok()).toBe(true)
    if(saved.id)await request.delete(`/api/scenarios/${saved.id}`)
  }
})

test('a saved credit allocation outside the revised semester is skipped when loading a trial', async ({ page, request }) => {
  const workspace = await (await request.get('/api/workspace')).json()
  const thesis = workspace.courses.find(c => c.planId === '2026' && c.name === '毕业设计（论文）')
  const trial = {
    planId: '2026', moves: [], selectedIds: [], semesterOverrides: { [thesis.id]: 7 },
    allowSameSemesterHalves: false, timetable: []
  }
  const savedResponse = await request.post('/api/scenarios', { data: { name: '归属学期回归', request: trial } })
  expect(savedResponse.ok()).toBe(true)
  const saved = await savedResponse.json()
  try {
    expect((await request.put(`/api/courses/${thesis.id}`, { data: { ...thesis, semester: '8' } })).ok()).toBe(true)
    await page.goto('/')
    await page.getByRole('button', { name: '课程试调表 Interactive planner' }).click()
    await expect(page.getByText('当前结果已更新', { exact: true })).toBeVisible()
    const preview = page.waitForResponse(response => response.url().endsWith('/api/scenarios/preview')
      && response.request().postDataJSON().allowSameSemesterHalves === false)
    await page.locator('.scenario-list article').filter({ hasText: '归属学期回归' })
      .getByRole('button', { name: '载入', exact: true }).click()
    expect((await preview).status()).toBe(200)
    await expect(page.getByRole('status')).toContainText('已跳过与当前开课学期不一致的学分归属')
    const persisted = (await (await request.get('/api/scenarios')).json()).find(s => s.id === saved.id)
    expect(JSON.parse(persisted.payload).semesterOverrides[thesis.id]).toBe(7)
  } finally {
    expect((await request.put(`/api/courses/${thesis.id}`, { data: thesis })).ok()).toBe(true)
    await request.delete(`/api/scenarios/${saved.id}`)
  }
})
