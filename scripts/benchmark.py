"""Run a reproducible loopback benchmark against a packaged jar on an isolated H2 database."""
import os, http.client, json, statistics, subprocess, time, hashlib, pathlib, sys
import xml.etree.ElementTree as ET
version = ET.parse('backend/pom.xml').getroot().findtext('{*}version')
jar = pathlib.Path('backend/target') / f'curriculum-impact-{version}.jar'
port = 19672
pathlib.Path('.runtime').mkdir(exist_ok=True)
log = open('.runtime/bench.log', 'w')
start = time.perf_counter()
java = str(pathlib.Path(os.environ['JAVA_HOME'])/'bin/java.exe') if 'JAVA_HOME' in os.environ else 'java'
proc = subprocess.Popen([java, *sys.argv[1:], '-jar', str(jar), '--spring.profiles.active=test',
                         '--app.seed=true', f'--server.port={port}'], stdout=log, stderr=log)
client = http.client.HTTPConnection('127.0.0.1',port, timeout=90)
def request(path, body=None):
    client.request('POST' if body else 'GET', '/api/'+path, json.dumps(body) if body else None,
                   {'Content-Type':'application/json','Accept-Encoding':'identity'})
    res = client.getresponse()
    data = res.read()
    assert res.status == 200, data[:500]
    return data
def memory():
    return int(subprocess.check_output(['powershell','-NoProfile','-Command',f'(Get-Process -Id {proc.pid}).WorkingSet64']))
try:
    for _ in range(60):
        if proc.poll() is not None: raise RuntimeError('See .runtime/bench.log')
        try:
            if json.loads(request('health'))['status']=='UP': break
        except OSError: client.close()
        time.sleep(.1)
    else: raise TimeoutError()
    print('ready',round(time.perf_counter()-start,2),'working set', memory(), 'jar',jar.stat().st_size,flush=True)
    workspace=json.loads(request('workspace'))
    root=next(c['id'] for c in workspace['courses'] if c['planId']=='2026' and c['name']=='C语言程序设计A')
    trial=dict(planId='2026', moves=[dict(courseId=root,semester='2',period='FIRST')], allowSameSemesterHalves=True)
    place=dict(request=trial,courseId=root)
    for path,body in [('workspace',None),('analysis',dict(oldPlanId='2022',newPlanId='2026',allowSameSemesterHalves=True)),
                      ('scenarios/preview',trial),('scenarios/preflight',place),
                      ('scenarios/repairs',dict(place,keepSelectedMove=True,maxExtraCourses=2))]:
        times=[]
        for i in range(15):
            t=time.perf_counter()
            data=request(path,body)
            if i>=5: times.append((time.perf_counter()-t)*1000)
        result=json.loads(data)
        digest=hashlib.sha256(json.dumps(result,sort_keys=True).encode()).hexdigest()[:12]
        print(path, len(data),digest,round(statistics.median(times),3),'ms',round(10000/sum(times),1),'req/s',
              result.get('evaluated',''),flush=True)
    print('working set',memory(),flush=True)
finally:
    client.close()
    proc.terminate()
    proc.wait()
    log.close()
