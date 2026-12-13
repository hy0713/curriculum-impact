import test from 'node:test'
import assert from 'node:assert/strict'
import {allowedCreditSemesters,allocationCourses,cleanCreditOverrides} from '../src/credits.js'
const course=(id,semester,more={})=>({id,semester,included:true,selectionGroup:'REQUIRED',...more})
test('credit allocation terms follow ranges, alternatives, defaults and unknown semesters',()=>{
  assert.deepEqual(allowedCreditSemesters(course('a','2-5')),[2,3,4,5])
  assert.deepEqual(allowedCreditSemesters(course('a','1/2')),[1,2])
  assert.deepEqual(allowedCreditSemesters(course('a','1-3/5')),[1,2,3,5])
  assert.deepEqual(allowedCreditSemesters(course('a','7—8')),[7,8])
  assert.deepEqual(allowedCreditSemesters(course('a','1-1')),[1])
  assert.equal(allowedCreditSemesters(course('a','')).length,8)
})
test('allocation controls remain available after assignment and excluded/unselected courses stay out',()=>{
  const list=[course('a','2-5',{creditSemester:3}),course('b','7-8',{creditSemester:8}),course('c',''),course('d','3'),course('e','1/2',{included:false}),course('f','2-5',{selectionGroup:'ELECTIVE'})]
  assert.deepEqual(allocationCourses(list,[]).map(c=>c.id),['a','b','c'])
  assert.deepEqual(allocationCourses(list,['f']).map(c=>c.id),['a','b','c','f'])
})
test('obsolete local allocations are removed while valid user choices are preserved',()=>{
  const list=[course('range','2-5'),course('fixed','3'),course('unknown',''),course('excluded','1/2',{included:false})]
  assert.deepEqual(cleanCreditOverrides(list,{range:8,fixed:3,unknown:6,missing:2,excluded:1}),{fixed:3,unknown:6})
  assert.deepEqual(cleanCreditOverrides(list,{range:4,fixed:null}),{range:4})
})
