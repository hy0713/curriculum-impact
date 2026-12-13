import test from 'node:test'
import assert from 'node:assert/strict'
import { moveCourse, graphOption } from '../src/domain.js'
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
