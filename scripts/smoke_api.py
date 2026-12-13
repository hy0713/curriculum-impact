"""对正在运行的真实服务做端到端API检查，临时试调记录在finally删除。"""
import json
import sys
from urllib.request import Request, urlopen

BASE = (sys.argv[1] if len(sys.argv) > 1 else 'http://127.0.0.1:8080').rstrip('/')


def call(path, body=None, method=None, text=False):
    data = None if body is None else json.dumps(body, ensure_ascii=False).encode('utf-8')
    request = Request(BASE + '/api' + path, data=data, method=method, headers={'Content-Type': 'application/json'} if data else {})
    with urlopen(request, timeout=20) as response:
        payload = response.read().decode('utf-8')
        return payload if text else json.loads(payload) if payload else None


def main():
    assert call('/health')['status'] == 'UP'
    workspace = call('/workspace')
    plans = {'2022', '2026'}
    courses = [course for course in workspace['courses'] if course['planId'] in plans]
    assert len(courses) == 162
    assert sum(edge['planId'] in plans for edge in workspace['prerequisites']) == 88
    c = next(c for c in courses if c['planId'] == '2026' and c['name'] == 'C语言程序设计A')
    py = next(c for c in courses if c['planId'] == '2026' and c['name'] == 'Python程序设计')
    analysis = dict(oldPlanId='2022', newPlanId='2026', oldSelectedIds=[], newSelectedIds=[], semesterOverrides={}, allowSameSemesterHalves=True)
    a = call('/analysis', analysis)
    assert (a['unresolvedOld'], a['unresolvedNew']) == (8, 1)
    assert a['newCredits']['semesters'][7]['credits'] == 14
    assert any(c['id']=='2026-C083' and c['name']=='面向对象程序设计' for c in courses)
    assert sum(g['oldPlanId']=='2022' and g['newPlanId']=='2026' for g in workspace['correspondences'])==81
    mining=next(x for x in courses if x['planId']=='2026' and x['name']=='数据挖掘与应用')
    assert any(g['type']=='MERGE' and len(g['oldCourseIds'])==2 and mining['id'] in g['newCourseIds'] for g in workspace['correspondences'])
    trial = dict(planId='2026', moves=[dict(courseId=c['id'], semester='2', period='FIRST')], selectedIds=[py['id']], semesterOverrides={}, allowSameSemesterHalves=True)
    preview = call('/scenarios/preview', trial)
    assert any(f['fromId'] == c['id'] and f['toId'] == py['id'] and f['severity'] == 'ERROR' for f in preview['introduced'])
    assert any(n['courseId'] == py['id'] for n in preview['affected'])
    preflight=call('/scenarios/preflight',dict(request=trial,courseId=c['id']))
    assert len(preflight['placements'])==32
    assert any(p['semester']=='2' and p['period']=='FIRST' and p['state']=='RED' for p in preflight['placements'])
    repairs=call('/scenarios/repairs',dict(request=trial,courseId=c['id'],keepSelectedMove=True,maxExtraCourses=1))
    assert repairs['suggestions'] and repairs['evaluated']<=256
    assert call('/workspace') == workspace, '预览不得改写原始数据'
    scenario = None
    try:
        scenario = call('/scenarios', dict(name='API冒烟临时试调', request=trial))
        assert any(s['id'] == scenario['id'] for s in call('/scenarios'))
        assert '试调新增问题' in call('/scenarios/report', trial, text=True)
        assert '未绑定先修项' in call('/reports/html', analysis, text=True)
        compare=dict(planId='2026',scenarioIds=[scenario['id']],selectedIds=[py['id']],semesterOverrides={},allowSameSemesterHalves=True,timetable=[])
        matrix=call('/scenarios/compare',compare)
        assert len(matrix['scenarios'])==2 and matrix['scenarios'][1]['introducedErrors']>0
        assert '试调方案并排比较报告' in call('/scenarios/compare/report',compare,text=True)
    finally:
        if scenario:
            call('/scenarios/' + scenario['id'], method='DELETE')
    assert call('/workspace') == workspace
    print('PASS: MySQL-backed seed (162 courses/81 correspondence groups), analysis, thesis credits, preflight, bounded repairs, downstream paths, scenario persistence, normalized comparison, all reports, original-data preservation.')


if __name__ == '__main__':
    main()
