"""有写入的补充回归，只允许显式指定本机8081隔离服务。"""
import json,sys,urllib.request,urllib.error,urllib.parse
base=sys.argv[1].rstrip('/');url=urllib.parse.urlparse(base)
assert url.hostname=='127.0.0.1' and url.port==8081,'This audit only writes to the isolated 8081 service'
def call(path,body=None):
    req=urllib.request.Request(base+'/api'+path,data=None if body is None else json.dumps(body).encode(),headers={'Content-Type':'application/json'})
    return json.load(urllib.request.urlopen(req))
w=call('/workspace')
groups=[g for g in w['correspondences'] if g['oldCourseIds'] and g['newCourseIds'] and g['status']!='REJECTED']
group=next(g for g in groups if (g['oldPlanId'],g['newPlanId'])==('2022','2026'))
for plan in ['2022','2026']:
    c=next(c for c in w['courses'] if c['planId']==plan).copy()
    c.update(id='AUDIT_LEGACY_'+plan,code='AUDIT-'+plan,name='独立测试课程'+plan,semester='1',period='FIRST',creditSemester=None,credits=1,source='隔离库检查',sourcePage=0,note='')
    call('/courses',c)
common={'oldPlanId':'2022','newPlanId':'2026','note':'隔离库单边对应回归'}
call('/mappings',{**common,'oldCourseId':None,'newCourseId':'AUDIT_LEGACY_2026'})
call('/mappings',{**common,'oldCourseId':'AUDIT_LEGACY_2022','newCourseId':None})
call('/correspondences',group)
result=call('/analysis',{'oldPlanId':'2022','newPlanId':'2026','oldSelectedIds':[],'newSelectedIds':[],'semesterOverrides':{},'allowSameSemesterHalves':True})
assert any(c['status']=='ADDED' and c['newCourse']['id']=='AUDIT_LEGACY_2026' for c in result['changes'])
assert any(c['status']=='REMOVED' and c['oldCourse']['id']=='AUDIT_LEGACY_2022' for c in result['changes'])
def rejected(g, reason):
    try:
        call('/mappings',{**common,'oldCourseId':g['oldCourseIds'][0],'newCourseId':g['newCourseIds'][0]})
        raise AssertionError('Invalid mapping was accepted')
    except urllib.error.HTTPError as e:
        detail=json.load(e)['detail']
        assert e.code==400 and reason in detail,(e.code,detail)
rejected(group,'对应组')
other=next((g for g in groups if g['oldPlanId']!='2022'),None)
if other:
    rejected(other,'不属于旧版方案')
print('PASS: one-sided ADDED/REMOVED mappings, group editing, active-group overlap and version validation.')
