package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;
import static org.assertj.core.api.Assertions.*;
import java.util.*;
import java.math.BigDecimal;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest @ActiveProfiles("test")
class InnovationIntegrationTest {
    @Autowired Store store;@Autowired CatalogService catalog;@Autowired AnalysisService analysis;
    @Autowired ScheduleService schedule;@Autowired ScheduleInsightsService insights;@Autowired CorrespondenceService correspondence;
    @Autowired ReportService reports;
    @Autowired ObjectMapper mapper;@Autowired JdbcTemplate jdbc;
    @BeforeEach void reset()throws Exception{
        for(String table:List.of("correspondence_audit","course_correspondence","schedule_scenario","course_mapping","prerequisite","course","curriculum_plan"))jdbc.update("DELETE FROM "+table);
        try(var in=new ClassPathResource("seed/workspace.json").getInputStream()){Workspace w=mapper.readValue(in,Workspace.class);w.plans().forEach(store::insertPlan);w.courses().forEach(store::insertCourse);w.prerequisites().forEach(store::savePrerequisite);}
    }
    Course c(String name){return store.courses().stream().filter(c->c.planId().equals("2026")&&c.name().equals(name)).findFirst().orElseThrow();}
    ScheduleRequest request(List<ScheduleMove> moves,List<String> selected,List<TimetableEntry> times){return new ScheduleRequest("2026",moves,selected,Map.of(),true,times);}
    TimetableEntry time(String id,String course,String kind,Integer sem,int day,int start,int end,int from,int to,String pattern){return new TimetableEntry(id,course,kind,sem,"FIRST",from,to,pattern,day,start,end,"");}
    @Test void crossPageObjectOrientedCourseIsPresentWithStableExistingIds(){
        assertThat(c("面向对象程序设计").id()).isEqualTo("2026-C083");assertThat(c("数据库原理及应用A").id()).isEqualTo("2026-C046");
        assertThat(c("面向对象程序设计").credits()).isEqualByComparingTo("4");
    }
    @Test void originalFirstReleaseDatasetIsCorrectedWithoutRenumbering()throws Exception{
        jdbc.update("DELETE FROM course WHERE id='2026-C083'");assertThat(store.courses()).hasSize(161);
        new SeedInstaller(store, mapper, correspondence, true).run(new org.springframework.boot.DefaultApplicationArguments(new String[0]));
        assertThat(store.courses().stream().filter(course -> Set.of("2022","2026").contains(course.planId()))).hasSize(162);
        assertThat(c("数据库原理及应用A").id()).isEqualTo("2026-C046");
    }
    @Test void additionalProgramLoadsIntoExistingDatabaseAndKeepsSameMajorBoundaries()throws Exception{
        var initializer=new SeedInstaller(store, mapper, correspondence, true);
        var args=new org.springframework.boot.DefaultApplicationArguments(new String[0]);
        var original=store.courses();
        initializer.run(args);
        assertThat(store.courses()).containsAll(original);
        assertThat(store.courses().stream().filter(c->c.planId().equals("EIS-2022"))).hasSize(74);
        assertThat(store.courses().stream().filter(c->c.planId().equals("EIS-2024"))).hasSize(77);
        assertThat(catalog.plan("EIS-2024").graduationCredits()).isEqualByComparingTo("169.5");
        assertThat(catalog.course("EIS-2022-MA010A").period()).isEqualTo("UNKNOWN");
        assertThat(catalog.course("EIS-2022-EI205A").note()).contains("小学期");
        assertThat(catalog.course("EIS-2024-EI205A").semester()).isEqualTo("7-8");
        var req=new AnalysisRequest("EIS-2022","EIS-2024",List.of(),List.of(),Map.of(),true);
        var result=analysis.analyze(req);
        assertThat(result.changes()).hasSize(76).noneMatch(change->change.status().equals("PENDING"));
        assertThat(result.changes()).filteredOn(change->change.correspondenceType().equals("SPLIT")).hasSize(1);
        assertThat(result.unresolvedOld()).isEqualTo(5);
        assertThat(result.unresolvedNew()).isEqualTo(5);
        assertThat(result.newCredits().warnings()).anyMatch(warning->warning.contains("天线或电路方向"));
        assertThatThrownBy(()->analysis.analyze(new AnalysisRequest("2022","EIS-2024",List.of(),List.of(),Map.of(),true)))
                .hasMessageContaining("同一专业");
        assertThat(analysis.impact(req,"EIS-2024-EI007A").newImpact()).isNotEmpty();
        assertThat(analysis.analyze(new AnalysisRequest("EIS-2022","EIS-2024",List.of(),
                List.of("EIS-2024-EI108B","EIS-2024-EI125A","EIS-2024-EI207A","EIS-2024-EI126A",
                        "EIS-2024-EI127A","EIS-2024-OT003A2022","EIS-2024-OT004A2022"),Map.of(),true))
                .newCredits().warnings()).noneMatch(warning->warning.contains("当前不足")||warning.contains("天线或电路方向"));
        var installed=store.workspace();
        initializer.run(args);
        assertThat(store.workspace()).isEqualTo(installed);
    }
    @Test void preflightColorAndSoftReminderAreIndependent(){
        Course c=c("C语言程序设计A"),py=c("Python程序设计");
        Preflight p=insights.preflight(new PlacementRequest(request(List.of(),List.of(py.id()),List.of()),c.id()));
        assertThat(p.placements()).hasSize(32);
        assertThat(p.placements()).anySatisfy(x->{assertThat(x.semester()).isEqualTo("1");assertThat(x.period()).isEqualTo("FIRST");assertThat(x.state()).isEqualTo("GREEN");});
        assertThat(p.placements()).anySatisfy(x->{assertThat(x.semester()).isEqualTo("2");assertThat(x.period()).isEqualTo("FIRST");assertThat(x.state()).isEqualTo("RED");});
        Preflight pySlots=insights.preflight(new PlacementRequest(request(List.of(),List.of(py.id()),List.of()),py.id()));
        assertThat(pySlots.placements()).anySatisfy(x->{assertThat(x.semester()).isEqualTo("2");assertThat(x.period()).isEqualTo("SECOND");assertThat(x.state()).isEqualTo("GREEN");assertThat(x.reminders()).isNotEmpty();});
    }
    @Test void collegeReviewUpgradesOldDefaultsAndKeepsTeacherEdits() throws Exception {
        var initializer = new SeedInstaller(store, mapper, correspondence, true);
        var args = new org.springframework.boot.DefaultApplicationArguments();
        initializer.run(args);
        com.fasterxml.jackson.databind.JsonNode baseline;
        try (var stream = new ClassPathResource("seed/college-review-baseline.json").getInputStream()) {
            baseline = mapper.readTree(stream);
        }
        // This fixture predates the one-time migration marker.
        jdbc.update("DELETE FROM plan_seed_state WHERE plan_id NOT IN ('2022','2026')");
        var originalCourses = Arrays.asList(mapper.treeToValue(baseline.get("courses"), Course[].class));
        String met = "MET-2018-CS001A", robot = "ROB-2020-MC108A";
        originalCourses.stream().filter(c -> Set.of(met, robot).contains(c.id())).forEach(store::updateCourse);
        jdbc.update("UPDATE course SET note=? WHERE id=?", "教师核对后的课程备注", robot);
        String automatic = "AUT-2018-2020-R-FL004A", manual = "AUT-2018-2020-R-EI004A";
        jdbc.update("DELETE FROM course_correspondence WHERE id IN (?, ?)", automatic, manual);
        store.insertMapping(new Mapping("teacher-map", "AUT-2018", "AUT-2020", "AUT-2018-EI004A",
                "AUT-2020-EI004A", "教师已核对"));

        initializer.run(args);
        assertThat(catalog.course(met).selectionGroup()).isEqualTo("REQUIRED");
        assertThat(catalog.course(robot).note()).isEqualTo("教师核对后的课程备注");
        assertThat(store.correspondences()).extracting(Correspondence::id).contains(automatic).doesNotContain(manual);
        assertThat(store.mappings()).extracting(Mapping::id).contains("teacher-map");
        var installed = store.workspace();
        initializer.run(args);
        assertThat(store.workspace()).isEqualTo(installed);
    }
    @Test void automationCollegeDistinguishesComparisonFromSingleVersionAnalysis() throws Exception {
        new SeedInstaller(store, mapper, correspondence, true).run(new org.springframework.boot.DefaultApplicationArguments());
        Set<String> automationPlans = Set.of("AUT-2018", "AUT-2020", "MEC-2018", "MEC-2020",
                "ELE-2018", "ELE-2020", "MET-2018", "ROB-2018", "ROB-2020");
        assertThat(store.plans()).filteredOn(plan -> automationPlans.contains(plan.id())).hasSize(9);
        assertThat(store.courses()).filteredOn(course -> automationPlans.contains(course.planId()))
                .hasSize(499).allSatisfy(CatalogService::validateCourseFields);
        assertThat(catalog.course("ROB-2020-MC108A").selectionGroup()).isEqualTo("REQUIRED");
        var automation = new AnalysisRequest("AUT-2018", "AUT-2020", List.of(), List.of(), Map.of(), true);
        assertThat(analysis.analyze(automation).changes()).noneMatch(change -> change.status().equals("PENDING"));

        var robot = new AnalysisRequest("ROB-2018", "ROB-2020", List.of(), List.of(), Map.of(), true);
        assertThat(analysis.analyze(robot).changes()).anySatisfy(change -> {
            assertThat(change.oldCourse().id()).isEqualTo("ROB-2018-AM202A");
            assertThat(change.newCourse().id()).isEqualTo("ROB-2020-AM202A");
            assertThat(change.changes()).contains("学分调整");
        });
        assertThat(analysis.impact(robot, "ROB-2020-CS002B").newImpact()).isNotEmpty();
        assertThat(analysis.analyze(robot).changes()).anyMatch(change -> change.status().equals("PENDING")
                && change.oldCourse() != null && change.oldCourse().id().equals("ROB-2018-AM214A"));

        var electrical = new AnalysisRequest("ELE-2018", "ELE-2020", List.of(), List.of(), Map.of(), true);
        var partial = analysis.analyze(electrical);
        assertThat(partial.changes()).isEmpty();
        assertThat(partial.oldCredits().planId()).isEqualTo("ELE-2018");
        assertThat(partial.newCredits()).isNull();
        assertThat(reports.report(electrical, null)).contains("暂无课程数据", "电气工程及其自动化 2020版")
                .doesNotContain("学期学分对比");

        var metrology = new AnalysisRequest("", "MET-2018", List.of(), List.of(), Map.of(), true);
        assertThat(analysis.analyze(metrology).newCredits().planId()).isEqualTo("MET-2018");
        assertThat(analysis.impact(metrology, "MET-2018-MA001A").changeStatus()).isEqualTo("SINGLE");
        assertThat(reports.report(metrology, "MET-2018-MA001A")).contains("测控技术与仪器 2018版", "已绑定的关联路径");
    }
    @Test void automationCollegeOptionRulesUseTheSelectedCourses() throws Exception {
        new SeedInstaller(store, mapper, correspondence, true).run(new org.springframework.boot.DefaultApplicationArguments());
        Workspace workspace = store.workspace();
        var doubleSelection = analysis.credits(workspace, "AUT-2020",
                List.of("AUT-2020-AM116A", "AUT-2020-EI005A"), Map.of());
        assertThat(doubleSelection.warnings()).anyMatch(w -> w.contains("最多选一门"));

        var unfinished = analysis.credits(workspace, "ROB-2020", List.of("ROB-2020-AM116A"), Map.of());
        assertThat(unfinished.warnings()).anyMatch(w -> w.contains("专业必选课程至少6学分"))
                .anyMatch(w -> w.contains("专业任选课程至少4学分"));
        var completed = analysis.credits(workspace, "ROB-2020",
                List.of("ROB-2020-AM116A", "ROB-2020-AM110B", "ROB-2020-AM221A",
                        "ROB-2020-MC115A", "ROB-2020-MC119A", "ROB-2020-OT003A", "ROB-2020-OT004A"), Map.of());
        assertThat(completed.warnings()).noneMatch(w -> w.contains("专业") || w.contains("创新创业类"));
    }
    @Test void exactTimeOverlapWarnsAndCanBeSaved()throws Exception{
        Course py=c("Python程序设计"),required=c("计算机科学与工程导论");
        var r=request(List.of(),List.of(py.id()),List.of(time("a",py.id(),"REGULAR",null,1,1,2,1,16,"ALL"),time("b",required.id(),"REGULAR",null,1,2,3,1,16,"ALL")));
        var p=schedule.preview(r);
        assertThat(p.timeWarnings()).anyMatch(x->x.kind().equals("EXACT_OVERLAP")&&x.courseId().equals(py.id())&&x.requiredCourseId().equals(required.id())&&!x.blocking());
        var saved=schedule.save(new SaveScenario("有时间提醒仍可保存",r));assertThat(saved.id()).isNotBlank();
    }
    @Test void oppositeParityDifferentDaysAndNonOverlappingSectionsDoNotClaimExactCollision(){
        Course py=c("Python程序设计"),required=c("计算机科学与工程导论");
        for(var requiredTime:List.of(time("b",required.id(),"REGULAR",null,1,1,2,1,16,"EVEN"),time("b",required.id(),"REGULAR",null,2,1,2,1,16,"ALL"),time("b",required.id(),"REGULAR",null,1,3,4,1,16,"ALL"))){
            var p=schedule.preview(request(List.of(),List.of(py.id()),List.of(time("a",py.id(),"REGULAR",null,1,1,2,1,16,"ODD"),requiredTime)));
            assertThat(p.timeWarnings()).noneMatch(x->x.courseId().equals(py.id())&&x.requiredCourseId().equals(required.id()));
        }
    }
    @Test void retakeOccurrenceDoesNotMoveOriginalCourseOrDoubleCountCredits(){
        Course source=c("C语言程序设计A"),required=c("数据结构");
        var r=request(List.of(),List.of(),List.of(time("a",source.id(),"RETAKE",3,2,3,4,1,16,"ALL"),time("b",required.id(),"REGULAR",null,2,3,4,1,16,"ALL")));
        var p=schedule.preview(r);
        assertThat(p.timeWarnings()).anyMatch(x->x.kind().equals("EXACT_OVERLAP")&&x.semester()==3&&x.message().contains("重修"));
        assertThat(p.courses().stream().filter(x->x.id().equals(source.id())).findFirst().orElseThrow().semester()).isEqualTo("1");
        var plain=schedule.preview(request(List.of(),List.of(),List.of()));assertThat(p.afterCredits().total()).isEqualByComparingTo(plain.afterCredits().total());
    }
    @Test void timetableValidationRejectsPartialDetailsAndWrongVersion(){
        Course py=c("Python程序设计");
        var partial=new TimetableEntry("a",py.id(),"REGULAR",null,"SECOND",1,null,"ALL",null,null,null,"");
        assertThatThrownBy(()->schedule.preview(request(List.of(),List.of(py.id()),List.of(partial)))).hasMessageContaining("完整填写");
        var old=store.courses().stream().filter(x->x.planId().equals("2022")).findFirst().orElseThrow();
        assertThatThrownBy(()->schedule.preview(request(List.of(),List.of(),List.of(time("a",old.id(),"RETAKE",3,1,1,2,1,16,"ALL"))))).hasMessageContaining("当前版本");
    }
    @Test void boundedRepairKeepsRequestedMoveAndNeverOverridesAutomatically(){
        Course source=c("C语言程序设计A"),py=c("Python程序设计");
        var r=request(List.of(new ScheduleMove(source.id(),"2","FIRST")),List.of(py.id()),List.of());
        var result=insights.repairs(new RepairRequest(r,source.id(),true,1));
        assertThat(result.evaluated()).isBetween(1,256);assertThat(result.suggestions()).isNotEmpty();
        for(var fix:result.suggestions()){
            assertThat(fix.additionalCourses()).isLessThanOrEqualTo(1);assertThat(fix.moves()).contains(new ScheduleMove(source.id(),"2","FIRST"));
            var p=schedule.preview(request(fix.moves(),r.selectedIds(),r.timetable()));assertThat(p.introduced()).noneMatch(x->x.severity().equals("ERROR"));
            assertThat(p.afterConflicts()).noneMatch(x->x.fromId().equals(source.id())&&x.toId().equals(py.id()));
        }
        assertThat(c("C语言程序设计A").semester()).isEqualTo("1");
    }
    @Test void repairDoesNotTreatUnknownTimeAsResolved(){
        Course source=c("C语言程序设计A"),py=c("Python程序设计");
        var r=request(List.of(new ScheduleMove(source.id(),"2","FIRST")),List.of(py.id()),List.of());
        var result=insights.repairs(new RepairRequest(r,source.id(),true,2));
        assertThat(result.suggestions()).allSatisfy(f->assertThat(f.moves()).noneMatch(m->m.period().equals("UNKNOWN")));
    }
    @Test void comparisonUsesCommonSelectionRulesAndIncludesBaseline()throws Exception{
        Course source=c("C语言程序设计A"),py=c("Python程序设计");
        var a=schedule.save(new SaveScenario("A",request(List.of(new ScheduleMove(source.id(),"2","FIRST")),List.of(),List.of())));
        var b=schedule.save(new SaveScenario("B",request(List.of(new ScheduleMove(py.id(),"2","SECOND")),List.of(py.id()),List.of())));
        var result=insights.compare(new CompareRequest("2026",List.of(a.id(),b.id()),List.of(py.id()),Map.of(),true,List.of()));
        assertThat(result.scenarios()).hasSize(3);assertThat(result.scenarios().get(0).id()).isEqualTo("baseline");assertThat(result.dataFingerprint()).hasSize(16);
        assertThat(result.scenarios().get(1).introducedErrors()).isGreaterThan(0);assertThat(result.scenarios().get(2).introducedErrors()).isZero();
        var totals=result.scenarios().stream().map(x->x.semesters().stream().map(SemesterCredit::credits).reduce(BigDecimal.ZERO,BigDecimal::add)).toList();
        assertThat(totals.get(0)).isEqualByComparingTo(totals.get(1)).isEqualByComparingTo(totals.get(2));
        assertThatThrownBy(()->insights.compare(new CompareRequest("2022",List.of(a.id()),List.of(),Map.of(),true,List.of()))).hasMessageContaining("不同版本");
    }
    @Test void inferredGroupsCoverAllRecordsAndPreserveMergeEvidence()throws Exception{
        assertThat(correspondence.infer("2022","2026")).isEqualTo(81);
        var groups=store.correspondences();assertThat(groups).hasSize(81).allSatisfy(g->assertThat(g.status()).isEqualTo("REVIEWED"));
        Set<String> covered=new HashSet<>();for(var g:groups){for(String id:g.oldCourseIds())assertThat(covered.add(id)).isTrue();for(String id:g.newCourseIds())assertThat(covered.add(id)).isTrue();}
        assertThat(covered).hasSize(162);
        var result=analysis.analyze(new AnalysisRequest("2022","2026",List.of(),List.of(),Map.of(),true));
        assertThat(result.changes()).noneMatch(x->x.status().equals("PENDING"));
        assertThat(result.changes()).anySatisfy(x->{assertThat(x.correspondenceType()).isEqualTo("MERGE");assertThat(x.oldCourses()).hasSize(2);assertThat(x.newCourses()).singleElement().satisfies(c->assertThat(c.name()).isEqualTo("数据挖掘与应用"));assertThat(x.provenance()).isEqualTo("REVIEWED");assertThat(x.evidence()).contains("4→3","16上机");});
        assertThat(correspondence.infer("2022","2026")).isZero();
    }
    @Test void rejectionConfirmationAndEditsAreAudited()throws Exception{
        correspondence.infer("2022","2026");var g=store.correspondences().stream().filter(x->x.type().equals("MERGE")).findFirst().orElseThrow();
        correspondence.save(new Correspondence(g.id(),g.oldPlanId(),g.newPlanId(),g.type(),g.oldCourseIds(),g.newCourseIds(),"CONFIRMED",g.confidence(),g.evidence(),"用户复核"));
        assertThat(store.correspondenceHistory(g.id())).hasSize(2);
        correspondence.save(new Correspondence(g.id(),g.oldPlanId(),g.newPlanId(),g.type(),g.oldCourseIds(),g.newCourseIds(),"REJECTED",g.confidence(),g.evidence(),"撤销此推断"));
        assertThat(correspondence.infer("2022","2026")).isZero();assertThat(store.correspondenceHistory(g.id())).hasSize(3);
    }
    @Test void mergeImpactAggregatesOldRootsAndNeverCopiesEdgesBetweenVersions()throws Exception{
        correspondence.infer("2022","2026");String practice=store.courses().stream().filter(x->x.planId().equals("2022")&&x.name().equals("数据挖掘实践项目")).findFirst().orElseThrow().id();
        var p=analysis.impact(new AnalysisRequest("2022","2026",List.of(),List.of(),Map.of(),true),practice);
        assertThat(p.notes()).anyMatch(x->x.contains("课程对应依据")).anyMatch(x->x.contains("不自动"));
        assertThat(p.newImpact()).isEmpty();
    }
    @Test void reviewMigrationUpdatesOnlyUntouchedDefaultsAndPreservesUserEdits()throws Exception{
        com.fasterxml.jackson.databind.JsonNode baseline;
        try(var in=new ClassPathResource("seed/review-baseline-20261103.json").getInputStream()){baseline=mapper.readTree(in);}
        Course old=mapper.convertValue(baseline.get("courses").get(0),Course.class);catalog.saveCourse(old,true);
        var defaults=Arrays.asList(mapper.convertValue(baseline.get("correspondences"),Correspondence[].class));
        var cloud=defaults.stream().filter(g->g.newCourseIds().contains(c("云计算与大数据").id())).findFirst().orElseThrow();store.saveCorrespondence(cloud);
        var py=defaults.stream().filter(g->g.newCourseIds().contains(c("Python程序设计").id())).findFirst().orElseThrow();
        var edited=new Correspondence(py.id(),py.oldPlanId(),py.newPlanId(),py.type(),py.oldCourseIds(),py.newCourseIds(),py.status(),py.confidence(),py.evidence(),"用户已经修改的备注");store.saveCorrespondence(edited);
        correspondence.reviewCanonicalData();
        assertThat(c("经典算法的设计与实现").selectionGroup()).isEqualTo("PROFESSIONAL_ELECTIVE");
        assertThat(store.correspondences()).anySatisfy(g->{assertThat(g.id()).isEqualTo(cloud.id());assertThat(g.type()).isEqualTo("RESTRUCTURED");assertThat(g.status()).isEqualTo("REVIEWED");});
        assertThat(store.correspondences()).contains(edited);assertThat(store.correspondenceHistory(cloud.id())).hasSize(2);
    }
    @Test void professionalElectiveCannotSatisfyOtherCharacteristicFiveCredits(){
        Course algorithms=c("经典算法的设计与实现"),py=c("Python程序设计"),aigc=c("生成式人工智能AIGC");
        assertThat(algorithms.selectionGroup()).isEqualTo("PROFESSIONAL_ELECTIVE");
        var credits=analysis.credits(store.workspace(),"2026",List.of(algorithms.id(),py.id(),aigc.id()),Map.of());
        assertThat(credits.warnings()).anyMatch(s->s.contains("其他专业特色选修当前不足5学分"));
        var communication=c("面向信息技术的沟通与写作");
        var enough=analysis.credits(store.workspace(),"2026",List.of(py.id(),aigc.id(),communication.id()),Map.of());
        assertThat(enough.warnings()).noneMatch(s->s.contains("其他专业特色选修当前不足5学分"));
    }
}
