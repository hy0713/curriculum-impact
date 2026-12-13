"""仅在8081隔离服务复现/验证合法长文本保存与旧库升级。"""
import json,sys,urllib.request,urllib.error,urllib.parse
from pathlib import Path
mode,base=sys.argv[1],sys.argv[2].rstrip('/');url=urllib.parse.urlparse(base)
assert url.hostname=='127.0.0.1' and url.port==8081,'Only isolated 8081 service is allowed'
def request(path,body=None,text=False):
    r=urllib.request.Request(base+'/api'+path,data=None if body is None else json.dumps(body).encode(),headers={'Content-Type':'application/json'})
    with urllib.request.urlopen(r) as response:return response.read().decode() if text else json.load(response)
w=request('/workspace');courses=[c for c in w['courses'] if c['planId']=='2026'][:30]
times=[{'id':f'LONG_{i}','courseId':c['id'],'kind':'REGULAR','semester':None,'period':'UNKNOWN','weekFrom':1,'weekTo':16,'weekPattern':'ALL','dayOfWeek':i%7+1,'sectionFrom':1,'sectionTo':2,'note':'备'*1000} for i,c in enumerate(courses)]
scenario={'name':'第三轮长备注试调','request':{'planId':'2026','moves':[],'selectedIds':[],'semesterOverrides':{},'allowSameSemesterHalves':True,'timetable':times}}
baseline=Path('.runtime/teacher-upgrade-baseline.json')
if mode=='capture':
    current={'scenarios':request('/scenarios'),'workspace':request('/workspace')}
    assert sum(g['oldPlanId']=='2022' and g['newPlanId']=='2026' for g in current['workspace']['correspondences'])==81,'Bootstrap has not completed'
    baseline.write_text(json.dumps(current,ensure_ascii=False,sort_keys=True),encoding='utf-8')
    print('CAPTURED: complete initialized dataset and existing scenario before TEXT-to-MEDIUMTEXT upgrade.')
elif mode=='before':
    small={**scenario,'name':'迁移前已有试调','request':{**scenario['request'],'timetable':[]}};request('/scenarios',small)
    baseline.write_text(json.dumps({'scenarios':request('/scenarios'),'workspace':request('/workspace')},ensure_ascii=False,sort_keys=True),encoding='utf-8')
    try:
        request('/scenarios',scenario)
        raise AssertionError('Scenario unexpectedly accepted the long payload before upgrade')
    except urllib.error.HTTPError as e:
        print('REPRODUCED: scenario',e.code,json.load(e)['detail'])
else:
    original=json.loads(baseline.read_text(encoding='utf-8'));current={'scenarios':request('/scenarios'),'workspace':request('/workspace')}
    assert current==original,'Existing data changed during storage upgrade'
    saved=request('/scenarios',scenario);assert json.loads(saved['payload'])==scenario['request']
    stored=next(s for s in request('/scenarios') if s['id']==saved['id']);assert stored==saved
    html=request('/scenarios/report',scenario['request'],text=True);assert '备'*1000 in html
    print('PASS: existing curriculum and trial data preserved; a >64KiB scenario saved, reloaded and exported intact.')
