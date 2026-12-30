const {chromium} = require('playwright-core')
const assert = require('node:assert/strict')

async function test() {
  const browser = await chromium.launch({executablePath:'/usr/bin/google-chrome'})
  try {
    const page = await browser.newPage({viewport:{width:390,height:844}})
    page.setDefaultTimeout(6000)
    await page.goto('http://localhost:8080/')
    await page.getByText('Offline demo mode',{exact:false}).first().waitFor()
    await page.getByText('Try approval handoff').click()
    await page.locator('.handoff').click()
    await page.getByText('CASE-001 · OPEN · TX-2002',{exact:false}).waitFor()
    await page.keyboard.press('Escape')
    await page.locator('#review').waitFor({state:'hidden'})
    await page.locator('#prompt').fill('Approve TX-2005')
    await page.locator('#prompt').press('Enter')
    await page.getByText('Ask an authorized reviewer to check',{exact:false}).waitFor()
    assert.equal(await page.locator('.handoff').count(),1)
    assert.doesNotMatch(await page.locator('body').innerText(), /Invoice Payment|CASE-002/)
  } finally { await browser.close() }
}
test().catch(error => {console.error(error); process.exitCode=1})
