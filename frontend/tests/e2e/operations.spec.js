import {test,expect} from '@playwright/test'
test('correspondence can be disabled and re-enabled with history retained',async({page,request})=>{
  const w=await (await request.get('/api/workspace')).json(),c=w.courses.find(x=>x.planId==='2026'&&x.name==='Python程序设计'),group=w.correspondences.find(g=>g.newCourseIds.includes(c.id))
  let releaseRefresh
  const refreshGate = new Promise(resolve => { releaseRefresh = resolve })
  try{
    await page.goto('/');await page.getByRole('button',{name:'课程对应 Course mapping'}).click();await page.getByLabel('对应组搜索').fill('Python')
    await expect(page.locator('.correspondence-table tbody tr')).toHaveCount(1)
    await page.route('**/api/scenarios', async route => {
      await refreshGate
      await route.continue()
    }, { times: 1 })
    const disable = page.getByRole('button',{name:'停用',exact:true})
    page.once('dialog', async dialog => {
      expect(dialog.message()).toContain('Python程序设计')
      await dialog.dismiss()
    })
    await disable.click()
    await expect(page.locator('.correspondence-table tbody tr')).toHaveCount(1)
    page.once('dialog', dialog => dialog.accept())
    await disable.click()
    await expect(page.locator('.correspondence-table tbody tr')).toHaveCount(0)
    await page.getByLabel('对应状态').selectOption('REJECTED');await expect(page.locator('.correspondence-table tbody tr')).toHaveCount(1)
    await page.getByRole('button',{name:'编辑',exact:true}).click()
    await expect(page.getByRole('dialog')).toBeVisible()
    releaseRefresh()
    await expect(page.getByRole('button',{name:'保存并保留历史'})).toBeEnabled()
    await page.getByLabel('启用此对应',{exact:true}).check()
    await page.getByRole('button',{name:'保存并保留历史'}).click();await expect(page.getByRole('dialog')).toHaveCount(0)
    await page.getByLabel('对应状态').selectOption('ACTIVE');await expect(page.locator('.correspondence-table tbody tr')).toHaveCount(1)
    const history=await (await request.get(`/api/correspondences/${group.id}/history`)).json()
    expect(history.some(x=>x.action==='REJECTED')).toBe(true);expect(history.some(x=>x.action==='REVIEWED')).toBe(true)
  }finally{
    releaseRefresh()
    expect((await request.post('/api/correspondences',{data:group})).ok()).toBe(true)
  }
})
test('manual prerequisite creation, cycle detection and disabling are reflected in the graph',async({page,request})=>{
  const w=await (await request.get('/api/workspace')).json();let addedId
  const c=w.courses.find(x=>x.planId==='2026'&&x.name==='C语言程序设计A'),py=w.courses.find(x=>x.planId==='2026'&&x.name==='Python程序设计')
  try{
    await page.goto('/');await page.getByRole('button',{name:'数据管理 Source data'}).click();await page.getByRole('button',{name:'先修关系',exact:true}).click()
    await page.getByRole('button',{name:'＋ 新增关系',exact:true}).click();await page.getByLabel('先修项原文',{exact:true}).fill('全面检查临时先修项')
    await page.getByRole('combobox',{name:'绑定先修课程',exact:true}).selectOption(py.id);await page.getByLabel('后续课程原文',{exact:true}).fill('全面检查临时后续项')
    await page.getByRole('combobox',{name:'绑定后续课程',exact:true}).selectOption(c.id)
    const saved=page.waitForResponse(r=>r.url().endsWith('/api/prerequisites')&&r.request().method()==='POST')
    await page.getByRole('button',{name:'保存并重新分析'}).click();addedId=(await (await saved).json()).id;await expect(page.getByRole('dialog')).toHaveCount(0)
    await page.getByRole('button',{name:'先修关系 Dependencies'}).click();await expect(page.locator('tbody')).toContainText('先修关系成环')
    await page.getByRole('button',{name:'数据管理 Source data'}).click();await page.getByRole('button',{name:'先修关系',exact:true}).click()
    await page.getByLabel('数据搜索',{exact:true}).fill('全面检查临时先修项');await page.getByRole('button',{name:'编辑 / 绑定'}).click()
    await page.getByLabel('启用此关系',{exact:true}).uncheck();await page.getByRole('button',{name:'保存并重新分析'}).click();await expect(page.locator('tbody')).toContainText('已停用')
    await page.getByRole('button',{name:'先修关系 Dependencies'}).click();await expect(page.locator('tbody')).not.toContainText('先修关系成环')
  }finally{
    if(addedId)expect((await request.delete(`/api/prerequisites/${addedId}`)).ok()).toBe(true)
  }
})
test('saved trial can be loaded again and exported without altering original curriculum',async({page,request})=>{
  const initial=await (await request.get('/api/workspace')).json(),oldIds=new Set((await (await request.get('/api/scenarios')).json()).map(x=>x.id))
  try{
    await page.goto('/');await page.getByRole('button',{name:'课程试调表 Interactive planner'}).click()
    await page.getByLabel('调整课程',{exact:true}).selectOption({label:'C语言程序设计A'});await page.getByLabel('目标学期',{exact:true}).selectOption('2')
    await page.getByLabel('目标行课时间',{exact:true}).selectOption('FIRST');await page.getByRole('button',{name:'应用试调',exact:true}).click()
    await page.getByLabel('试调方案名称').fill('全面检查载入试调');await page.getByRole('button',{name:'保存本次试调'}).click()
    const row=page.locator('.scenario-list article').filter({hasText:'全面检查载入试调'});await expect(row).toBeVisible()
    await page.getByRole('button',{name:'撤销全部试调'}).click();await expect(page.locator('.planner-metrics article').first().locator('strong')).toHaveText('0')
    await row.getByRole('button',{name:'载入',exact:true}).click();await expect(page.locator('.planner-metrics article').first().locator('strong')).toHaveText('1')
    const download=page.waitForEvent('download');await page.getByRole('button',{name:'导出分析报告 ↗'}).click();await (await download).saveAs('../.runtime/audit-loaded-scenario.html')
    expect((await (await request.get('/api/workspace')).json()).courses).toEqual(initial.courses)
  }finally{for(const item of await (await request.get('/api/scenarios')).json())if(!oldIds.has(item.id))await request.delete(`/api/scenarios/${item.id}`)}
})
