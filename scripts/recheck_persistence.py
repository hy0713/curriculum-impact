"""在8081隔离服务准备/核对重启持久化数据，不访问主库。"""
import json,sys,urllib.request,urllib.parse
from pathlib import Path
mode,base=sys.argv[1],sys.argv[2].rstrip('/');target=urllib.parse.urlparse(base)
assert target.hostname=='127.0.0.1' and target.port==8081,'Only the isolated 8081 service is allowed'
def api(path,body=None):
    request=urllib.request.Request(base+'/api'+path,data=None if body is None else json.dumps(body).encode(),headers={'Content-Type':'application/json'})
    return json.load(urllib.request.urlopen(request))
path=Path('.runtime/teacher-recheck-persistence.json')
if mode=='prepare':
    api('/scenarios',{'name':'重启持久化验证','request':{'planId':'2026','moves':[{'courseId':'2026-C083','semester':'3','period':'FIRST'}],'selectedIds':[],'semesterOverrides':{},'allowSameSemesterHalves':True,'timetable':[]}})
    group=api('/workspace')['correspondences'][0];group['note']='重启后应保留的人工备注';api('/correspondences',group)
    data={'scenarios':api('/scenarios'),'workspace':api('/workspace'),'history':api('/correspondences/'+group['id']+'/history'),'groupId':group['id']}
    path.write_text(json.dumps(data,ensure_ascii=False,sort_keys=True),encoding='utf-8')
    print('PREPARED: saved scenario and correspondence history.')
else:
    original=json.loads(path.read_text(encoding='utf-8'));group_id=original['groupId']
    current={'scenarios':api('/scenarios'),'workspace':api('/workspace'),'history':api('/correspondences/'+group_id+'/history'),'groupId':group_id}
    assert current==original,'Stored data changed after restarting the isolated application'
    print('PASS: application restart preserved every captured course, prerequisite, correspondence, history and scenario field.')
