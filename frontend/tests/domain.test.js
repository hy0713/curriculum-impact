import test from 'node:test'
import assert from 'node:assert/strict'
import { moveCourse, graphOption, searchKey, matchesCourse, semesterInput } from '../src/domain.js'
const c = {id:'a',name:'A',semester:'1',period:'FIRST',credits:2}
test('repeated drag replaces move and returning to original removes it',()=>{
  let moves=moveCourse([],c,2,'SECOND');assert.equal(moves.length,1)
  moves=moveCourse(moves,c,3,'FIRST');assert.equal(moves.length,1);assert.equal(moves[0].semester,'3')
  assert.deepEqual(moveCourse(moves,c,1,'FIRST'),[])
})
test('graph omits unresolved and disabled edges and preserves prerequisite arrow direction',()=>{
  const b={...c,id:'b',name:'B',semester:'2'}
  const option=graphOption([c,b],[{fromId:'a',toId:'b',enabled:true},{fromId:null,toId:'b',enabled:true},{fromId:'b',toId:'a',enabled:false}])
  assert.equal(option.series[0].links.length,1)
  assert.equal(option.series[0].links[0].source,'a');assert.equal(option.series[0].links[0].target,'b')
})
test('sparse semester subgraph avoids an almost flat coordinate transform',()=>{
  const option=graphOption([c,{...c,id:'b',name:'B',semester:'6'},{...c,id:'d',name:'D',semester:'7'}],[])
  const y=option.series[0].data.map(n=>n.y),x=option.series[0].data.map(n=>n.x)
  const spanY=Math.max(...y)-Math.min(...y),spanX=Math.max(...x)-Math.min(...x)
  assert.ok(spanY>0&&spanY>=spanX/20)
})
test('graph keeps coordinate spacing independent of the viewport, including a single column', () => {
  const nodes = [c, {...c,id:'b'}, {...c,id:'d',semester:'7'}]
  for (const list of [nodes, nodes.slice(0,2), [c]]) {
    const [series] = graphOption(list, [], ['a']).series
    assert.equal(series.width, list.length === 3 ? 768 : 2)
    assert.equal(series.height, list.length === 3 ? 72 : list.length === 2 ? 68 : 2)
    assert.equal(series.scaleLimit.min, 1)
    assert.ok(series.data.every(n => n.symbolSize >= 24))
  }
})
test('course search normalizes the query and the name, code and record id', () => {
  const item = { name:'Ｃ语言程序设计Ａ', code:'CS002A', id:'2026-C042' }
  for (const text of ['　c语言 ', ' ｃｓ００２Ａ', '２０２６－ｃ０４２ ', '  '])
    assert.equal(matchesCourse(item, searchKey(text)), true)
  assert.equal(matchesCourse(item, searchKey('cs002b')), false)
})
test('semester formatting accepts common range separators without silently repairing invalid input', () => {
  for (const text of ['7 - 8', '７－８', '7 到 8', '７至８', '　7~8 ']) assert.equal(semesterInput(text),'7-8')
  assert.equal(semesterInput(' １ ／ ２—３ '),'1/2—3')
  for (const text of ['7—8','1/2','8-7','7 8','7--8','9','']) assert.equal(semesterInput(text),text)
})
