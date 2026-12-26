package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;
import static cn.edu.curriculum.Revision.*;
import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class WorkflowRegressionTest {
  @Autowired Store store;
  @Autowired CatalogService catalog;
  @Autowired CorrespondenceService groups;
  @Autowired CsvService csv;
  @Autowired AnalysisService analysis;
  @Autowired ScheduleService schedule;
  @Autowired ScheduleInsightsService insights;
  @Autowired ReportService reports;
  @Autowired RevisionService revisions;
  @Autowired JdbcTemplate jdbc;
  @Autowired ObjectMapper mapper;

  private void boot() throws Exception {
    var args = new DefaultApplicationArguments();
    new SeedInstaller(store, mapper, groups, true).run(args);
  }

  @BeforeEach void install() throws Exception {
    for (String table : List.of("correspondence_audit","course_correspondence","schedule_scenario","course_mapping",
        "prerequisite","course","curriculum_plan")) jdbc.update("DELETE FROM " + table);
    boot();
  }

  private void replace(String plan, String missing) throws Exception {
    String contents = new String(csv.exportCourses(plan, false), StandardCharsets.UTF_8);
    StringBuilder rows = new StringBuilder();
    for (String row : contents.lines().toList()) {
      if (row.startsWith(missing + ",")) continue;
      rows.append(row.replace("C语言程序设计A,4.00,", "C语言程序设计A,3.75,")).append('\n');
    }
    csv.importCourses(plan, new ByteArrayInputStream(rows.toString().getBytes(StandardCharsets.UTF_8)), true);
  }

  @Test void replaceDoesNotLookLikeAnOldDatabaseOnRestart() throws Exception {
    replace("2026", "2026-C083");
    var imported = store.workspace();
    assertThat(catalog.course("2026-C042").credits()).isEqualByComparingTo("3.75");
    boot();
    boot();
    assertThat(store.findCourse("2026-C083")).isNull();
    assertThat(store.workspace()).isEqualTo(imported);
    groups.infer("2022","2026");
    assertThat(store.correspondences()).filteredOn(g -> g.newCourseIds().contains("2026-C042"))
        .singleElement().satisfies(g -> assertThat(g.evidence()).doesNotContain("4学分"));
  }

  @Test void replaceDoesNotRestoreDeletedGroupsEvenWithOriginalIds() throws Exception {
    replace("2026", "2026-C082");
    replace("AUT-2018", "none");
    var imported = store.workspace();
    boot();
    assertThat(store.correspondences()).hasSize(imported.correspondences().size());
    assertThat(store.workspace()).isEqualTo(imported);
  }

  @Test void userReplacementWinsEvenWhenEveryRemainingCourseAndEdgeMatchesTheOldSample() throws Exception {
    var edges = csv.exportPrerequisites("2026", false);
    var courses = new String(csv.exportCourses("2026", false), StandardCharsets.UTF_8)
      .replaceFirst("(?m)^2026-C083,.*\\R?", "");
    csv.importCourses("2026", new ByteArrayInputStream(courses.getBytes(StandardCharsets.UTF_8)), true);
    csv.importPrerequisites("2026", new ByteArrayInputStream(edges));
    var imported = store.workspace();
    assertThat(store.findCourse("2026-C083")).isNull();
    assertThat(jdbc.queryForObject("SELECT origin FROM plan_seed_state WHERE plan_id='2026'",String.class)).isEqualTo("REPLACED");
    boot();
    assertThat(store.workspace()).isEqualTo(imported);
  }

  @Test void unmarkedLegacyCopyWithOneUserEditIsNotMistakenForTheOriginal() throws Exception {
    jdbc.update("DELETE FROM plan_seed_state");
    jdbc.update("DELETE FROM course_correspondence WHERE new_plan_id='2026'");
    jdbc.update("DELETE FROM course WHERE id='2026-C083'");
    jdbc.update("UPDATE course SET credits=3.75 WHERE id='2026-C042'");
    var legacy = store.slice("2022","2026");
    assertThat(legacy.courses()).hasSize(161);
    boot();
    assertThat(store.slice("2022","2026")).isEqualTo(legacy);
    assertThat(jdbc.queryForObject("SELECT origin FROM plan_seed_state WHERE plan_id='2026'",String.class)).isEqualTo("MIGRATED");
  }

  private AnalysisRequest pair(String a, String b) {
    return new AnalysisRequest(a,b,List.of(),List.of(),Map.of(),true);
  }

  @Test void pendingIsNotAnAdditionOrRemoval() {
    var request = pair("ROB-2018","ROB-2020");
    assertThat(analysis.analyze(request).changes()).filteredOn(c -> c.status().equals("PENDING")).hasSize(23)
        .allSatisfy(c -> assertThat(c.correspondenceType()).isEqualTo("PENDING"));
    assertThat(reports.report(request,null)).doesNotContain("未建立对应\n目录");
  }

  @Test void splitKeepsSameInclusionAndUnknownPeriodsStayUncertain() {
    var result = analysis.analyze(pair("2022","2026")).changes();
    assertThat(result).filteredOn(c -> c.newCourses().stream().anyMatch(k -> k.id().equals("2026-C032")))
        .singleElement().satisfies(c -> assertThat(c.changes()).contains("独立设课拆分","行课时间段标注变化")
            .doesNotContain("开课时间调整","修读分组或计入口径调整","学分调整"));
    assertThat(result).filteredOn(c -> c.oldCourses().stream().anyMatch(k -> k.id().equals("2022-C066")))
        .singleElement().satisfies(c -> assertThat(c.changes()).contains("修读分组或计入口径调整","开课时间调整","学分调整"));
  }

  @Test void unknownPeriodInOneSemesterDoesNotMaskAKnownChangeInAnother() {
    var a = catalog.course("2022-C001").withTiming("1","UNKNOWN",null);
    var b = catalog.course("2022-C002").withTiming("2","FIRST",null);
    var c = catalog.course("2026-C001").withTiming("1","UNKNOWN",null);
    var d = catalog.course("2026-C002").withTiming("2","SECOND",null);
    var group = new Correspondence("test","2022","2026","RESTRUCTURED",List.of(a.id(),b.id()),List.of(c.id(),d.id()),
        "CONFIRMED","","","");
    var data = new Workspace(List.of(), List.of(a,b,c,d), List.of(),List.of(),List.of(group));
    assertThat(analysis.changes(data,"2022","2026")).singleElement().satisfies(row ->
        assertThat(row.changes()).contains("开课时间调整").doesNotContain("行课时间段标注变化"));
  }

  private ScheduleRequest trial(String plan, List<ScheduleMove> moves) {
    return new ScheduleRequest(plan,moves,List.of(),Map.of(),true);
  }

  @Test void noEdgesMeansNoEvidenceNotThirtyTwoGreenLights() {
    for (String course : List.of("2026-C083","AUT-2020-AM101A")) {
      var t = trial(catalog.course(course).planId(),List.of());
      var p = insights.preflight(new PlacementRequest(t,course));
      assertThat(p.placements()).hasSize(32).allMatch(cell -> cell.state().equals("GRAY"));
      assertThat(p.scope()).contains("0 条");
    }
  }

  @Test void noEdgesAreNeverReportedAsZeroVerifiedProblems() throws Exception {
    var t = trial("AUT-2020",List.of(new ScheduleMove("AUT-2020-AM101A","3","FIRST")));
    var saved = schedule.save(new SaveScenario("没有先修记录",t));
    var r = new CompareRequest("AUT-2020",List.of(saved.id()),List.of(),Map.of(),true,List.of());
    String html = org.springframework.web.util.HtmlUtils.htmlUnescape(reports.comparisonReport(r));
    assertThat(html).contains("缺少可检查关系","新增明确冲突</td><td>—</td><td>—","时间待核实项</td><td>—</td><td>—");
  }

  private TimetableEntry slot(String id) {
    return new TimetableEntry("T"+id,id,"REGULAR",null,"UNKNOWN",10,16,"ALL",1,1,2,"");
  }

  @Test void exactWeekAndDayStillNeedAnActualSemester() {
    String id = "2022-C030";
    var slots = List.of(slot(id),slot("2022-C006"),slot("2022-C007"));
    var t = new ScheduleRequest("2022",List.of(),List.of(id),Map.of(id,2),true,slots);
    assertThat(schedule.preview(t).timeWarnings()).filteredOn(x -> x.requiredCourseId().equals("2022-C006")
        || x.requiredCourseId().equals("2022-C007")).hasSize(2)
        .allSatisfy(x -> {assertThat(x.kind()).isEqualTo("POSSIBLE_OVERLAP");assertThat(x.evidence()).contains("学期");});
    var fixed = new ScheduleRequest("2022",List.of(new ScheduleMove(id,"2","SECOND")),List.of(id),Map.of(),true,slots);
    assertThat(schedule.preview(fixed).timeWarnings()).filteredOn(x -> x.kind().equals("EXACT_OVERLAP"))
        .singleElement().satisfies(x -> assertThat(x.semester()).isEqualTo(2));
  }

  @Test void effectiveCreditAllocationIsTraceableInAllReports() throws Exception {
    var overrides = Map.of("2026-C066",7);
    var request = new AnalysisRequest("2022","2026",List.of(),List.of(),overrides,true);
    assertThat(reports.report(request,null)).contains("默认学分归第8学期","本次计入第7学期");
    var t = new ScheduleRequest("2026",List.of(new ScheduleMove("2026-C042","2","FIRST")),List.of(),overrides,false);
    assertThat(reports.scheduleReport(t)).contains("毕业设计（论文）","本次计入第7学期");
    var saved = schedule.save(new SaveScenario("复查", t));
    var compare = new CompareRequest("2026",List.of(saved.id()),List.of(),overrides,false,List.of());
    assertThat(reports.comparisonReport(compare)).contains("先修必须安排在更早学期","毕业设计（论文）",
        "本次计入第7学期","C语言程序设计A","第2学期","上半学期","调整明细");
  }

  @Test void currentTrialBecomesAnIndependentDraftWithSameCreditsAndChecks() {
    var selection = List.of("2026-C073");
    var settings = new ScheduleRequest("2026", List.of(new ScheduleMove("2026-C042","2","FIRST")),
      selection,Map.of("2026-C066",7,"2026-C034",3),false,List.of(slot("2026-C073")));
    var source = store.workspace();
    var preview = schedule.preview(settings);
    assertThat(reports.scheduleReport(settings)).contains("本次选修与方向范围","Python程序设计","2026-C073","2026-C042");
    var detail = revisions.fromTrial(new FromTrial("按试调修订",preview.planVersion(),settings));
    assertThat(detail.review().beforeCredits()).isEqualTo(preview.beforeCredits());
    assertThat(detail.review().afterCredits()).isEqualTo(preview.afterCredits());
    assertThat(detail.review().blockers()).containsExactlyElementsOf(preview.afterConflicts().stream()
      .filter(c -> c.severity().equals("ERROR")).toList());
    assertThat(detail.draft().selectedIds()).isEqualTo(selection);
    assertThat(detail.draft().allowSameSemesterHalves()).isFalse();
    assertThat(detail.baseline().data().courses()).contains(catalog.course("2026-C042"),catalog.course("2026-C066"));
    assertThat(detail.draft().courses()).filteredOn(c -> c.id().equals("2026-C042")).singleElement()
      .satisfies(c -> assertThat(c.semester()).isEqualTo("2"));
    assertThat(detail.draft().courses()).filteredOn(c -> c.id().equals("2026-C066")).singleElement()
      .satisfies(c -> assertThat(c.creditSemester()).isEqualTo(7));
    assertThat(revisions.detail(detail.entry().id())).isEqualTo(detail);
    assertThat(store.workspace()).isEqualTo(source);
    assertThatThrownBy(() -> revisions.finalizeRevision(detail.entry().id(),new Finalize(1,true)))
      .hasMessageContaining("明确先修冲突");
    assertThat(reports.revisionReport(detail)).contains("由课程试调创建",preview.planVersion());
  }

  @Test void transferRejectsStaleVersionsAndCrossPlanAllocationsWithoutCreatingPartialDrafts() {
    var settings = trial("2026",List.of(new ScheduleMove("2026-C042","2","FIRST")));
    var version = schedule.preview(settings).planVersion();
    var prior = revisions.list();
    var other = new ScheduleRequest("2026",settings.moves(),List.of(),Map.of("2022-C065",7),true);
    assertThatThrownBy(() -> revisions.fromTrial(new FromTrial("跨版",version,other))).hasMessageContaining("本版课程");
    var c = catalog.course("2022-C037");
    catalog.saveCourse(c.withTiming("2","FIRST",null),true);
    assertThat(schedule.preview(settings).planVersion()).isEqualTo(version);
    var changed = catalog.course("2026-C042");
    catalog.saveCourse(changed.withTiming("3","FIRST",null),true);
    assertThatThrownBy(() -> revisions.fromTrial(new FromTrial("过期",version,settings)))
      .isInstanceOf(org.springframework.web.server.ResponseStatusException.class).hasMessageContaining("409");
    assertThat(revisions.list()).isEqualTo(prior);
  }

  @Test void selectedComparisonColumnUsesCommonRulesAndMovingACourseOverridesItsAllocation() throws Exception {
    var settings = new ScheduleRequest("2026",List.of(new ScheduleMove("2026-C066","5","FULL")),
      List.of(),Map.of(),false);
    var saved = schedule.save(new SaveScenario("历史试调",settings));
    var comparison = insights.compare(new CompareRequest("2026",List.of(saved.id()),List.of("2026-C073"),
      Map.of("2026-C066",7),true,List.of()));
    var column = comparison.scenarios().get(1);
    var request = new ScheduleRequest("2026",column.moves(),comparison.selectedIds(),Map.of("2026-C066",7),true);
    var result = revisions.fromTrial(new FromTrial("备选",comparison.dataFingerprint(),request));
    assertThat(reports.scheduleReport(request)).contains("试调前手动归第7学期","默认学分归第8学期","本次计入第5学期");
    assertThat(reports.revisionReport(result)).contains("基线重算时的手动学分归属","第7学期");
    assertThat(result.review().afterCredits().semesters()).isEqualTo(column.semesters());
    assertThat(result.review().beforeCredits().semesters().get(6).courseIds()).contains("2026-C066");
    assertThat(result.review().afterCredits().semesters().get(4).courseIds()).contains("2026-C066");
    assertThat(schedule.scenarios()).contains(saved);
  }

  @Test void parentPublicationRemainsVisibleWhenTheChildRemovesAnElective() {
    var t = new ScheduleRequest("2026",List.of(new ScheduleMove("2026-C075","7","FIRST")),List.of("2026-C067"),Map.of(),true);
    var original = revisions.fromTrial(new FromTrial("父稿",schedule.preview(t).planVersion(),t));
    var parent = revisions.finalizeRevision(original.entry().id(),new Finalize(1,true));
    var child = revisions.create(new Create("子稿",null,parent.entry().id()));
    var draft = child.draft();
    var after = new Draft(draft.courses().stream().filter(c -> !c.id().equals("2026-C067")).toList(),
      draft.prerequisites(),List.of(),draft.allowSameSemesterHalves());
    var result = revisions.save(child.entry().id(),new Save(1,after));
    assertThat(result.baseline().parentCredits().total()).isEqualByComparingTo("129");
    assertThat(result.review().beforeCredits().total()).isEqualByComparingTo("127");
    assertThat(result.review().afterCredits().total()).isEqualByComparingTo("127");
    assertThat(reports.revisionReport(result)).contains("父稿定版时","129.00","127.00");
    assertThat(revisions.detail(parent.entry().id())).isEqualTo(parent);
  }
}
