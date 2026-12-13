"""经原PDF逐项校核的课程目录对应；保留来源，不冒充教师逐项认定。"""
import hashlib
import json
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
workspace=json.loads((ROOT/'backend/src/main/resources/seed/workspace.json').read_text(encoding='utf-8'))
catalog={v:{c['name']:c for c in workspace['courses'] if c['planId']==v} for v in ('2022','2026')}
used=set(); groups=[]


def add(old,new,kind,confidence,evidence):
    a=[catalog['2022'][n] for n in old];b=[catalog['2026'][n] for n in new]
    ids=[c['id'] for c in a+b]
    assert not used.intersection(ids),ids
    used.update(ids)
    refs='；'.join(f"{c['planId']}版PDF第{c['sourcePage']}页“{c['name']}”{c['credits']:g}学分" for c in a+b)
    key='|'.join(sorted(ids))
    groups.append(dict(id='I'+hashlib.sha1(key.encode()).hexdigest()[:20],oldPlanId='2022',newPlanId='2026',type=kind,
        oldCourseIds=[c['id'] for c in a],newCourseIds=[c['id'] for c in b],status='REVIEWED',confidence=confidence,
        evidence=evidence+' 记录依据：'+refs,note='资料校核批次：20261103-R2。用于两版课程目录对照；内容大纲的逐项等价不在现有材料核验范围内。'))


add(['数据挖掘与应用','数据挖掘实践项目'],['数据挖掘与应用'],'MERGE','MEDIUM',
    '按理论与上机整合关系对照：2022分别为32学时讲授和32学时上机，2026为48学时（32讲授、16上机）；组内学分4→3。新表的16在“上机”栏，不是“实验”栏。CS125A由旧实践课代码变为新版课程代码，因此按两旧对一新处理；不表示旧课全部内容均保留。')
add(['并行计算','并行计算实践项目'],['并行计算'],'MERGE','MEDIUM',
    '按理论与上机整合关系对照：2022两门各2学分，分别为32讲授和32上机；2026一门3学分，48学时含40讲授和8上机。组内学分4→3，开课由第6学期调整至第4学期；不是仅删除上机内容。')
add(['云计算导论','大数据应用基础'],['云计算与大数据'],'RESTRUCTURED','MEDIUM',
    '数据科学方向课程由两条调整为一条，名称覆盖云计算与大数据，目录条目学分4→2。按方向课程重组比对，不将其写成两个旧课程教学内容已全部合并或逐项承接。')
add(['大学物理B'],['大学物理B','大学物理实验B'],'SPLIT','HIGH',
    '按实验独立设课对照：2022大学物理B为4学分、64学时（52讲授、12实验）；2026为3学分物理、48讲授学时（42线下、6线上）和1学分独立实验、16实验学时。均在第2学期，条目学分4→4，合计学时64→64。')
add(['劳动教育与实践'],['劳动教育理论','劳动教育实践'],'SPLIT','HIGH',
    '原1学分劳动教育与实践拆成理论0.5和实践0.5；新版两条处于不计专业总学分的综合模块。原始条目学分相等，不代表计入口径相同。')
add(['形势与政策1','形势与政策2','形势与政策3','形势与政策4'],
    ['形势与政策Ⅰ','形势与政策Ⅱ','形势与政策Ⅲ','形势与政策Ⅳ','形势与政策Ⅴ','形势与政策Ⅵ','形势与政策Ⅶ'],'RESTRUCTURED','HIGH',
    '系列课程由4条调整为7条，原合计2学分，新版前6条各0.25、第7条0.5，合计仍2学分。按系列重组展示，避免任意把旧四条与新前四条作逐门等价。')
add(['人生规划与职前教育','创新创业教育基础','TRIZ创新方法','创业培训','创新、发明与知识产权实践'],
    ['职业规划与创新创业基础','创新创业实践'],'RESTRUCTURED','LOW',
    '职业规划与创新创业相关模块作结构对照，不建立旧课逐门等价。旧四门创新创业课程为备选、至少修2学分，另有未列为具体课程的4学分实践说明；新版“基础”模块列职业规划与创新创业基础、创新创业实践，各2学分。不能将本组备选条目学分合计当作毕业要求变化。')
aliases=[('高等数学1C','高等数学1'),('高等数学2C','高等数学2'),('线性代数C','线性代数'),
    ('概率论与数理统计C','概率论与数理统计A'),('面向对象程序设计(Java)A','面向对象程序设计'),
    ('工程导论','计算机科学与工程导论'),('Linux操作系统编程','操作系统编程'),
    ('人工智能导论（双语）','人工智能基础（双语）'),('计算机图形学B','计算机图形学'),
    ('Java企业级应用开发（JavaEE）','Java企业级应用开发'),('机器学习','机器学习基础与实践'),
    ('基于深度学习的计算机视觉实践项目','智能视觉系统开发实践')]
for old,new in aliases:
    confidence='LOW' if old.startswith('基于深度') else 'MEDIUM' if old=='机器学习' else 'HIGH'
    kind='RESTRUCTURED' if old.startswith('基于深度') else 'RENAME'
    reason='课程核心名称、课程代码主体或修读位置对应，按名称及课内安排调整进行目录对照；学分、时间、分组差异另行列示，不据名称认定大纲内容完全相同。'
    if old=='机器学习':reason='两版机器学习条目均2学分、32学时；旧版24讲授＋8上机，新版16讲授＋16上机，标题增加“基础与实践”，开课由第6学期上半调整到第4学期上半。按名称及课内安排变化对照。'
    if confidence=='LOW':reason='两版视觉方向均配有第6学期下半、2学分、32上机学时的实践单元，但标题和附表先修项发生较大变化。按实践单元重组对照，不认定仅更名或内容等价；新版“深度学习基础与实践”独立列为另一条目录新增，未与本实践课混并。'
    add([old],[new],kind,confidence,reason)
for name,a in catalog['2022'].items():
    if a['id'] not in used and name in catalog['2026'] and catalog['2026'][name]['id'] not in used:
        add([name],[name],'EQUIVALENT','HIGH','两版课程中文名称一致，按同名课程的跨版记录对应；已核对原表名称、代码、学分、学期及时间段，变化另行比较。')
for version in ('2022','2026'):
    for name,c in catalog[version].items():
        if c['id'] in used:continue
        add([name] if version=='2022' else [],[name] if version=='2026' else [],
            'REMOVED' if version=='2022' else 'ADDED','LOW' if version=='2022' else 'MEDIUM',
            '旧版具体课程表列有该独立条目，新版未列同名条目，且没有足够材料建立其他对应，按目录移除处理；不表示教学内容必然取消。' if version=='2022' else
            '新版具体课程表列有该独立条目，旧版未列同名条目，且没有足够材料建立其他对应，按目录新增处理；不表示相关内容在旧版教学中从未出现。')
assert len(used)==len(workspace['courses'])
(ROOT/'backend/src/main/resources/seed/inferred-correspondences.json').write_text(json.dumps(groups,ensure_ascii=False,indent=2),encoding='utf-8')
(ROOT/'data/inferred-correspondences.json').write_text(json.dumps(groups,ensure_ascii=False,indent=2),encoding='utf-8')
(ROOT/'data/reviewed-correspondences.json').write_text(json.dumps(groups,ensure_ascii=False,indent=2),encoding='utf-8')
lines=['# 两版课程对应校核记录','','已按原PDF课程表及附表逐项校核；用于课程目录对照，不冒充教师对课程大纲逐项认定。','','|类型|旧版|新版|校核依据|','|---|---|---|---|']
by_id={c['id']:c for c in workspace['courses']}
for g in groups:lines.append('|'+ '|'.join([g['type'],'、'.join(by_id[i]['name'] for i in g['oldCourseIds']) or '—','、'.join(by_id[i]['name'] for i in g['newCourseIds']) or '—',g['evidence']])+'|')
(ROOT/'data/课程对应推断记录.md').write_text('\n'.join(lines)+'\n',encoding='utf-8')
(ROOT/'data/课程对应校核记录.md').write_text('\n'.join(lines)+'\n',encoding='utf-8')
from collections import Counter
print('Groups:',len(groups),'covered records:',len(used),'types:',dict(Counter(g['type'] for g in groups)))
