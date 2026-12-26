"""只读复算内置方案的预检、影响路径和学分。用法见 docs/验证记录.md。"""
import argparse
from collections import Counter, defaultdict
from decimal import Decimal
from http.client import HTTPConnection
from itertools import product
import json
import re
from urllib.parse import urlsplit


def terms(raw):
    result = set()
    for part in raw.split('/') if raw else []:
        bounds = list(map(int, re.split('[-–—]', part)))
        result.update(range(bounds[0], bounds[-1] + 1))
    return result


def order(left, right, allow_halves):
    before, after = terms(left['semester']), terms(right['semester'])
    if not before or not after:
        return 'REVIEW'
    if max(before) < min(after):
        return 'OK'
    if min(before) > max(after):
        return 'ERROR'
    if len(before) > 1 or len(after) > 1:
        return 'REVIEW'
    if not allow_halves:
        return 'ERROR'
    periods = left['period'], right['period']
    if 'UNKNOWN' in periods:
        return 'REVIEW'
    return 'OK' if periods == ('FIRST', 'SECOND') else 'ERROR'


def shortest_paths(ids, edges):
    # Floyd-Warshall provides an independent check of the application's multi-source BFS.
    costs = {i: {i: 0} for i in ids}
    for e in edges:
        costs[e['fromId']][e['toId']] = 1
    for k in ids:
        for i in ids:
            if k in costs[i]:
                for j, distance in costs[k].items():
                    costs[i][j] = min(costs[i].get(j, len(ids) + 1), costs[i][k] + distance)
    return costs


def check_credit_summary(rows, selected, overrides, result):
    sums, allocation = [Decimal(0) for _ in range(8)], {}
    pending, excluded, not_chosen = set(), set(), set()
    for c in rows:
        i = c['id']
        if not c['included']:
            excluded.add(i)
        elif c['selectionGroup'] != 'REQUIRED' and i not in selected:
            not_chosen.add(i)
        else:
            allowed = terms(c['semester'])
            term = overrides.get(i) or c['creditSemester']
            if not term and len(allowed) == 1:
                term = next(iter(allowed))
            if term:
                allocation[i] = term
                sums[term-1] += Decimal(str(c['credits']))
            else:
                pending.add(i)
    reported = [(i, t['semester']) for t in result['semesters'] for i in t['courseIds']]
    assert len(reported) == len(allocation) and dict(reported) == allocation, result['planId']
    assert [Decimal(str(t['credits'])) for t in result['semesters']] == sums, result['planId']
    assert Decimal(str(result['total'])) == sum(sums)
    assert pending == set(result['unallocatedIds'])
    assert excluded == set(result['excludedIds'])
    assert not_chosen == set(result['unselectedIds'])


def verify(api):
    data = api('workspace')
    courses = {c['id']: c for c in data['courses']}
    assert (len(data['plans']), len(courses), len(data['prerequisites']), len(data['correspondences'])) == (13, 812, 299, 288), \
        '请使用初始示例数据，不要在日常工作库上运行复测'
    programs = defaultdict(list)
    for plan in data['plans']:
        programs[plan['major']].append(plan['id'])
    pairs = {}
    for versions in programs.values():
        old, new = (sorted(versions) if len(versions) == 2 else ('', versions[0]))
        for p in versions:
            pairs[p] = dict(oldPlanId=old, newPlanId=new, allowSameSemesterHalves=True)
    groups = {i: g for g in data['correspondences'] if g['status'] != 'REJECTED'
              for i in g['oldCourseIds'] + g['newCourseIds']}
    edges, incomplete, incident = defaultdict(list), set(), defaultdict(list)
    for e in data['prerequisites']:
        if not e['enabled']:
            continue
        ends = e['fromId'], e['toId']
        if not all(ends):
            incomplete.update(ends)
            continue
        edges[e['planId']].append(e)
        for i in set(ends):
            assert courses[i]['planId'] == e['planId']
            incident[i].append(e)
    distances, coverage, states = {}, {}, Counter()
    credit_checks = 0
    for plan in pairs:
        ids = [i for i in courses if courses[i]['planId'] == plan]
        distances.update(shortest_paths(ids, edges[plan]))
        if not ids:
            continue
        linked = sum(bool(incident[i]) for i in ids)
        coverage[plan] = [linked, len(ids), len(edges[plan])]
        for all_selected in (False, True):
            selected = [i for i in ids if all_selected and courses[i]['selectionGroup'] != 'REQUIRED' and courses[i]['included']]
            overrides = {i: min(terms(courses[i]['semester'])) for i in ids
                         if all_selected and courses[i]['included'] and len(terms(courses[i]['semester'])) > 1}
            result = api('scenarios/preview', dict(planId=plan, selectedIds=selected, semesterOverrides=overrides,
                                                   moves=[], allowSameSemesterHalves=True))
            assert result['coverage']['linkedCourses'] == linked
            assert result['coverage']['boundEdges'] == len(edges[plan])
            check_credit_summary([courses[i] for i in ids], selected, overrides, result['afterCredits'])
            credit_checks += 1

    expected_positions = set(product('12345678', ('FIRST', 'SECOND', 'FULL', 'UNKNOWN')))
    for key, course in courses.items():
        for halves in (True, False):
            body = dict(planId=course['planId'], allowSameSemesterHalves=halves, moves=[])
            result = api('scenarios/preflight', dict(request=body, courseId=key))
            assert len(result['placements']) == 32 and result['checkedEdges'] == len(incident[key]), key
            assert {(x['semester'], x['period']) for x in result['placements']} == expected_positions, key
            for cell in result['placements']:
                moved = dict(semester=cell['semester'], period=cell['period'])
                problems = {}
                for arc in incident[key]:
                    a, b = arc['fromId'], arc['toId']
                    severity = order(moved if a == key else courses[a], moved if b == key else courses[b], halves)
                    if severity != 'OK':
                        problems[arc['id']] = severity
                expected = ('RED' if 'ERROR' in problems.values() else 'YELLOW' if problems or key in incomplete
                            else 'GREEN' if incident[key] else 'GRAY')
                assert expected == cell['state'], (key, halves, moved, expected, cell)
                assert problems == {c['id']: c['severity'] for c in cell['problems']}, (key, moved, cell)
                states[expected] += 1

    checked_sides = paths = 0
    for i, course in courses.items():
        pair = pairs[course['planId']]
        result = api('impact/' + i, pair)
        for side in ('old', 'new'):
            roots = groups[i][side + 'CourseIds'] if i in groups else ([i] if pair[side+'PlanId'] == course['planId'] else [])
            wanted = {}
            for src in roots:
                for dest, distance in distances[src].items():
                    if dest not in roots:
                        wanted[dest] = min(wanted.get(dest, distance), distance)
            nodes = result[side + 'Impact']
            assert len(nodes) == len(wanted), (i, side, wanted)
            assert {x['courseId']: x['distance'] for x in nodes} == wanted, (i, side, wanted)
            for node in nodes:
                path = node['pathIds']
                assert path[0] in roots and path[-1] == node['courseId'] and len(path) == node['distance'] + 1
                assert all(distances[a].get(b) == 1 for a, b in zip(path, path[1:]))
                paths += 1
            checked_sides += 1
    assert data == api('workspace'), '检查期间原始数据发生变化，需在隔离环境重测'
    return dict(courses=len(courses), positions=sum(states.values()), states=states, creditChecks=credit_checks,
                impactSides=checked_sides, paths=paths, coverage=coverage)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('url', help='隔离服务地址，例如 http://127.0.0.1:19681')
    args = parser.parse_args()
    address = urlsplit(args.url)
    if not __debug__ or address.hostname != '127.0.0.1' or address.scheme != 'http' or not address.port:
        parser.error('请使用带端口的本机 HTTP 地址，且不要关闭断言')
    conn = HTTPConnection(address.hostname, address.port, timeout=30)

    def call(route, body=None):
        conn.request('POST' if body else 'GET', '/api/' + route, json.dumps(body) if body else None,
                     {'Content-Type':'application/json'})
        response = conn.getresponse()
        payload = response.read()
        assert response.status == 200, (route, response.status, payload[:256])
        return json.loads(payload)

    try:
        print(json.dumps(verify(call), ensure_ascii=False, indent=2))
    finally:
        conn.close()
