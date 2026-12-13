import {test,expect} from '@playwright/test'

test('overview keeps single-version data distinct and fits compact screens',async({page})=>{
  await page.goto('/')
  await expect(page.locator('.stats b').first()).toHaveText('83')
  await expect(page.locator('.plot button')).toHaveCount(8)
  await expect(page.locator('.plot i')).toHaveCount(16)
  await page.getByLabel('培养方案专业').selectOption('测控技术与仪器')
  await expect(page.locator('.plot i')).toHaveCount(8)
  await expect(page.locator('.stats b').nth(1)).toHaveText('—')
  for(const width of [390,768,1440]){
    await page.setViewportSize({width,height:900})
    expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true)
  }
  await page.getByRole('button',{name:'打开课程试调表'}).click()
  await expect(page.getByLabel('试调版本')).toHaveValue('MET-2018')
})
