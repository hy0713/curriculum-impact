"""将已提取的两版 PDF 表格整理为可复核的种子数据；不用于任意 PDF 自动识别。"""
import csv
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
RAW = ROOT / 'tmp' / 'curricula-20261103'
OUT = ROOT / 'backend/src/main/resources/seed'
EXISTING = json.loads((OUT/'workspace.json').read_text(encoding='utf-8'))['courses'] if (OUT/'workspace.json').exists() else []


def clean(value):
    return re.sub(r'\s+', '', value or '')


def norm(value):
    return clean(value).replace('（', '(').replace('）', ')').lower()


def courses_for(year):
    pages = json.loads((RAW / f'{year}.json').read_text(encoding='utf-8'))
    courses = []
    source = f'{year}版计算机科学与技术专业人才培养方案'
    existing_ids = {c['name']:c['id'] for c in EXISTING if c['planId']==str(year)}
    next_number = max([int(i.rsplit('C',1)[1]) for i in existing_ids.values()] or [0])+1
    for page in pages[25:31] if year == 2022 else pages[12:20]:
        for table in page['tables']:
            for row in table:
                idx = next((i for i, val in enumerate(row) if i >= 7 and
                            re.fullmatch(r'[★核核心必选修课]+', clean(val)) and
                            ('必' in clean(val) or '选修' in clean(val)) and
                            re.fullmatch(r'\d+(\.\d+)?', clean(row[i-1]))), None)
                if idx is None:
                    continue
                code, name = clean(row[idx-4]), clean(row[idx-3])
                if not name or name == '小计':
                    continue
                semester, half = clean(row[-2]), clean(row[-1])
                group = 'REQUIRED' if '必' in clean(row[idx]) else 'ELECTIVE'
                if year == 2022:
                    dirs = [['云计算导论', '大数据应用基础'], ['计算机体系结构', '编译技术'],
                            ['计算机图形学B', '数字图像处理'], ['Java企业级应用开发（JavaEE）', '软件测试技术']]
                    if name in ['创新创业教育基础', 'TRIZ创新方法', '创业培训', '创新、发明与知识产权实践']:
                        group = 'ELECTIVE_INNOVATION'
                else:
                    dirs = [['云计算与大数据', '数据挖掘与应用'], ['并行计算', '编译技术'],
                            ['Java企业级应用开发', '软件测试技术'], ['计算机图形学', '数字图像处理']]
                    if name in ['软硬件协同设计', '软硬件协同开发实践项目']:
                        group = 'SPECIAL_SYSTEM'
                    if name in ['计算机视觉', '智能视觉系统开发实践']:
                        group = 'SPECIAL_VISION'
                    if name in ['机器学习基础与实践', '深度学习基础与实践', 'AI+行业案例课程', '大模型技术与实践']:
                        group = 'CROSS'
                    if name == '经典算法的设计与实现':
                        group = 'PROFESSIONAL_ELECTIVE'
                for i, names in enumerate(dirs, 1):
                    if name in names:
                        group = f'DIR_{i}'
                excluded = year == 2026 and name in ['劳动教育理论', '劳动教育实践', '国家安全教育', '大学生心理健康', '就业指导']
                module = '综合模块（不计总学分）' if excluded else ('方向课程' if group.startswith('DIR') else ('选修课程' if group != 'REQUIRED' else '公共及基础必修'))
                if group == 'PROFESSIONAL_ELECTIVE':
                    module = '专业课程选修（不属于特色培养“其他”）'
                note = '由PDF课程设置表整理；学分归属与开课时间分开保存。'
                if name == '毕业设计（论文）':
                    note += '按用户确认口径，14学分计入第8学期；原文7—8学期保留。'
                if not code:
                    note += '原表课程代码为空，使用独立记录编号。'
                course_id=existing_ids.get(name)
                if course_id is None:
                    course_id=f'{year}-C{next_number:03}';next_number+=1
                courses.append(dict(id=course_id, planId=str(year), code=code, name=name,
                                    credits=float(row[idx-1]), semester=semester,
                                    period='FIRST' if '上半' in half else 'SECOND' if '下半' in half else 'UNKNOWN',
                                    selectionGroup=group, module=module, included=not excluded,
                                    creditSemester=8 if name == '毕业设计（论文）' else None,
                                    source=source, sourcePage=page['page'], note=note))
    # PDF 的2026概率统计代码末尾6跨页，按原文拼接，而非另造一门课。
    for c in courses:
        if year == 2026 and c['code'] == 'MS004A202':
            c['code'] += '6'
            c['note'] += '课程代码跨第14—15页，已拼接末尾6。'
    return pages, courses


def relations_for(year, pages, courses):
    records, previous = [], None
    for page in pages[31:35] if year == 2022 else pages[20:24]:
        for table in page['tables']:
            for row in table:
                ni, ti, pi = (3, 4, 5) if year == 2022 else (2, 3, 4)
                if len(row) <= pi:
                    continue
                name, semester, raw = clean(row[ni]), clean(row[ti]), clean(row[pi])
                if name and re.fullmatch(r'[1-8]', semester) and raw and raw != '先修课程':
                    previous = dict(name=name, raw=raw, page=page['page'])
                    records.append(previous)
                elif not name and not semester and raw and previous and year == 2022:
                    previous['raw'] += raw
    aliases = {
        '操作系统原理': '操作系统原理B', '操作系统': '操作系统原理B',
        'C语言程序设计': 'C语言程序设计A', '计算机组成原理': '计算机组成原理A',
        '数据库原理及应用': '数据库原理及应用A',
        '面向对象程序设计（Java）': '面向对象程序设计(Java)A' if year == 2022 else '面向对象程序设计',
        '面向对象程序设计': '面向对象程序设计(Java)A' if year == 2022 else '面向对象程序设计',
        '线性代数': '线性代数C' if year == 2022 else '线性代数',
        '概率统计': '概率论与数理统计C',
        '概率论与数理统计': '概率论与数理统计C' if year == 2022 else '概率论与数理统计A',
        '大学物理': '大学物理B', '数字电路与逻辑设计': '数字电路与逻辑设计B',
        '人工智能基础': '人工智能基础（双语）',
        'Java企业级应用开发（J2EE）': 'Java企业级应用开发（JavaEE）',
        '计算机图形学': '计算机图形学B' if year == 2022 else '计算机图形学',
        '软硬协同设计': '软硬件协同设计', '软硬协同开发实践项目': '软硬件协同开发实践项目',
        '智能视觉系统开发实践项目': '智能视觉系统开发实践', '生成式人工智能': '生成式人工智能AIGC'
    }
    aliases = {norm(k): v for k, v in aliases.items()}

    def resolve(raw):
        matches = [c for c in courses if norm(c['name']) == norm(raw)]
        if len(matches) == 1:
            return matches[0]['id'], ''
        alias = aliases.get(norm(raw))
        matches = [c for c in courses if alias and norm(c['name']) == norm(alias)]
        if len(matches) == 1:
            return matches[0]['id'], f'名称绑定：{raw} → {matches[0]["name"]}；可在关系页修改。'
        return None, f'原文“{raw}”无法唯一对应课程，保留待绑定，不参与已解析图的计算。'

    edges = []
    for rec in records:
        to_id, target_note = resolve(rec['name'])
        for raw in rec['raw'].split('、'):
            from_id, note = resolve(raw)
            edges.append(dict(id=f'{year}-P{len(edges)+1:03}', planId=str(year), fromId=from_id,
                              toId=to_id, fromName=raw, toName=rec['name'],
                              source=f'{year}版培养方案附表{4 if year == 2022 else 6}', sourcePage=rec['page'],
                              note='导师已同意直接采用方案附表；名称绑定可继续复核与修改。' + target_note + note,
                              enabled=True))
    return edges


def write_csv(path, records):
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open('w', encoding='utf-8-sig', newline='') as stream:
        writer = csv.DictWriter(stream, fieldnames=list(records[0]))
        writer.writeheader()
        writer.writerows(records)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    plans, all_courses, all_edges = [], [], []
    for year in (2022, 2026):
        pages, courses = courses_for(year)
        edges = relations_for(year, pages, courses)
        plans.append(dict(id=str(year), name=f'计算机科学与技术 · {year}版', major='计算机科学与技术',
                          versionLabel=str(year), source=f'{year}版学院人才培养方案PDF',
                          graduationCredits=165.5 if year == 2022 else 161,
                          directionRule='方向4必选，方向1—3至少选择1个；对应选修方向随必修方向。' if year == 2022 else
                          '专业方向4选2；专业特色系统研发/智能视觉二选一至少4学分；其他至少5，交叉融合至少2。'))
        all_courses.extend(courses)
        all_edges.extend(edges)
        write_csv(ROOT / f'data/{year}/courses.csv', courses)
        write_csv(ROOT / f'data/{year}/prerequisites.csv', edges)
        print(year, 'courses', len(courses), 'prerequisites', len(edges), 'unresolved', sum(not e['fromId'] or not e['toId'] for e in edges))
    (OUT / 'workspace.json').write_text(json.dumps(dict(plans=plans, courses=all_courses, prerequisites=all_edges, mappings=[]), ensure_ascii=False, indent=2), encoding='utf-8')
    database = ROOT / 'database'
    database.mkdir(exist_ok=True)
    schema = (ROOT / 'backend/src/main/resources/schema.sql').read_text(encoding='utf-8')
    (database / '01_schema.sql').write_text('CREATE DATABASE IF NOT EXISTS curriculum_impact CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;\nUSE curriculum_impact;\n' + schema, encoding='utf-8')
    def sql(value):
        if value is None: return 'NULL'
        if isinstance(value, bool): return 'TRUE' if value else 'FALSE'
        if isinstance(value, (int, float)): return str(value)
        return "'" + str(value).replace('\\', '\\\\').replace("'", "''") + "'"
    statements = ['-- 仅用于空表初始化；应用首次启动也会导入相同种子，二者选一。', 'USE curriculum_impact;', 'START TRANSACTION;']
    for table, records in [('curriculum_plan', plans), ('course', all_courses), ('prerequisite', all_edges)]:
        for record in records:
            columns = ','.join(re.sub(r'([A-Z])', lambda m: '_' + m[1].lower(), key) for key in record)
            statements.append(f'INSERT INTO {table} ({columns}) VALUES ({",".join(sql(v) for v in record.values())});')
    statements.append('COMMIT;')
    (database / '02_seed.sql').write_text('\n'.join(statements) + '\n', encoding='utf-8')


if __name__ == '__main__':
    main()
