"""隔离服务中验证错误导入返回400、完整状态回滚。"""
import json,sys,urllib.request,urllib.error,urllib.parse
base=sys.argv[1].rstrip('/');url=urllib.parse.urlparse(base)
assert url.hostname=='127.0.0.1' and url.port==8081,'Only isolated 8081 service may be tested'
def get(path):return json.load(urllib.request.urlopen(base+'/api'+path))
def snapshot():
    return {'workspace':get('/workspace'),'scenarios':get('/scenarios')}
original=snapshot()
corrupt_course=b'name,credits,semester,period,selectionGroup\n'+b''.join((f'valid{i}'+('x'*100)+',2,1,FIRST,REQUIRED\n').encode() for i in range(100))+b'bad\xff,2,1,FIRST,REQUIRED\n'
cases=[
    ('truncated-course','/plans/2026/import/courses?replace=true',b'name,credits,semester,period,selectionGroup\nvalid,2,1,FIRST,REQUIRED\nshort,2,1\n'),
    ('duplicate-course','/plans/2026/import/courses?replace=true',b'name,name,credits,semester,period,selectionGroup\nfirst,last,2,1,FIRST,REQUIRED\n'),
    ('duplicate-edge','/plans/2026/import/prerequisites',b'fromName,toName,toName\nfirst,last,shadow\n'),
    ('invalid-course-utf8','/plans/2026/import/courses?replace=true',corrupt_course)
]
for name,path,content in cases:
    boundary='RecheckCsvBoundary';body=(f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="check.csv"\r\nContent-Type: text/csv\r\n\r\n').encode()+content+f'\r\n--{boundary}--\r\n'.encode()
    request=urllib.request.Request(base+'/api'+path,data=body,headers={'Content-Type':'multipart/form-data; boundary='+boundary})
    try:urllib.request.urlopen(request);raise AssertionError(name+' was accepted')
    except urllib.error.HTTPError as e:assert e.code==400 and json.load(e)['detail'],name
    assert snapshot()==original,name+' changed stored data'
print('PASS: 4 malformed imports returned HTTP 400 and preserved all courses, relations, correspondences and scenarios.')
