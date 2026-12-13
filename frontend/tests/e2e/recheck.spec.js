import {test,expect} from '@playwright/test'
test('obsolete comparison errors are ignored and current comparison can retry successfully',async({page,request})=>{
  const r={planId:'2026',moves:[{courseId:'2026-C083',semester:'3',period:'FIRST'}],selectedIds:[],semesterOverrides:{},allowSameSemesterHalves:true,timetable:[]}
  const saved=await (await request.post('/api/scenarios',{data:{name:'复检比较试调',request:r}})).json()
  try{
    await page.goto('/');await page.getByRole('button',{name:'课程试调表 Interactive planner'}).click()
    const choice=page.locator('.comparison-choices').getByLabel('复检比较试调',{exact:true})
    await choice.check();let started=false
    await page.route('**/api/scenarios/compare',async route=>{started=true;await new Promise(resolve=>setTimeout(resolve,500));await route.fulfill({status:400,contentType:'application/problem+json',body:JSON.stringify({detail:'已失效比较请求的错误'})})})
    const late=page.waitForResponse(response=>response.url().endsWith('/api/scenarios/compare'))
    await page.getByRole('button',{name:'并排比较所选方案'}).click();await expect.poll(()=>started).toBe(true)
    await choice.uncheck();await late;await expect(page.locator('[role=alert]')).toHaveCount(0)
    await page.unroute('**/api/scenarios/compare')
    await page.route('**/api/scenarios/compare',route=>route.fulfill({status:400,contentType:'application/problem+json',body:JSON.stringify({detail:'当前比较失败'})}))
    await choice.check();await page.getByRole('button',{name:'并排比较所选方案'}).click();await expect(page.locator('[role=alert]')).toContainText('当前比较失败')
    await page.unroute('**/api/scenarios/compare')
    await page.getByRole('button',{name:'并排比较所选方案'}).click();await expect(page.locator('.comparison-table')).toBeVisible()
    await expect(page.locator('[role=alert]')).toHaveCount(0)
  }finally{if(saved.id)await request.delete(`/api/scenarios/${saved.id}`)}
})
