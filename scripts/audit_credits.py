"""只读独立核算：从课程字段自行累计，不调用后端学分工具函数。"""
import json, os, re, urllib.request
from decimal import Decimal
BASE=os.environ.get('APP_URL','http://127.0.0.1:8080')
def api(path,body=None):
    req=urllib.request.Request(BASE+'/api'+path,data=None if body is None else json.dumps(body).encode(),headers={'Content-Type':'application/json'})
    return json.load(urllib.request.urlopen(req))
def terms(raw):
    result=set()
    for item in raw.split('/'):
        if re.fullmatch(r'[1-8][-—–][1-8]',item):
            result.update(range(int(item[0]),int(item[2])+1))
        else:result.update(map(int,re.findall('[1-8]',item)))
    return sorted(result)
w=api('/workspace');count=0
groups=['DIR_1','DIR_2','DIR_3','DIR_4']
selections=[[],*[[g] for g in groups],*[list(pair) for pair in __import__('itertools').combinations(groups,2)],['ALL']]
for chosen_groups in selections:
    chosen={p:[c['id'] for c in w['courses'] if c['planId']==p and c['included'] and (c['selectionGroup'] in chosen_groups or chosen_groups==['ALL']) and c['selectionGroup']!='REQUIRED'] for p in ['2022','2026']}
    for assign in [False,True]:
        overrides={c['id']:(terms(c['semester']) or [3])[-1] for c in w['courses'] if assign and c['included'] and len(terms(c['semester']))!=1 and c['creditSemester'] is None}
        result=api('/analysis',{'oldPlanId':'2022','newPlanId':'2026','oldSelectedIds':chosen['2022'],'newSelectedIds':chosen['2026'],'semesterOverrides':overrides,'allowSameSemesterHalves':True})
        for plan,key in [('2022','oldCredits'),('2026','newCredits')]:
            sums=[Decimal(0) for _ in range(8)];ids=[set() for _ in range(8)];pending=set();excluded=set();unselected=set()
            for c in w['courses']:
                if c['planId']!=plan:continue
                if not c['included']:excluded.add(c['id']);continue
                if c['selectionGroup']!='REQUIRED' and c['id'] not in chosen[plan]:unselected.add(c['id']);continue
                allowed=terms(c['semester']);term=overrides.get(c['id'],c['creditSemester'])
                if term is None and len(allowed)==1:term=allowed[0]
                if term is None:pending.add(c['id']);continue
                sums[term-1]+=Decimal(str(c['credits']));ids[term-1].add(c['id'])
            actual=result[key]
            assert Decimal(str(actual['total']))==sum(sums),(plan,chosen_groups,assign,'total')
            assert set(actual['unallocatedIds'])==pending
            assert set(actual['excludedIds'])==excluded
            assert set(actual['unselectedIds'])==unselected
            for i,row in enumerate(actual['semesters']):assert Decimal(str(row['credits']))==sums[i] and set(row['courseIds'])==ids[i]
            count+=1
print(f'PASS: {count} independent credit summaries; all eight semesters, course ids, totals, pending and exclusions reconcile. No data was modified.')
