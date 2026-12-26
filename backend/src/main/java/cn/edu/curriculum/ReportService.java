package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ReportService {
  private final AnalysisService analysis;
  private final CatalogService catalog;
  private final ScheduleService schedule;
  private final ScheduleInsightsService insights;

  public ReportService(AnalysisService analysis, CatalogService catalog, ScheduleService schedule, ScheduleInsightsService insights) {
    this.analysis = analysis;
    this.catalog = catalog;
    this.schedule = schedule;
    this.insights = insights;
  }
  // Values enter HTML only through text() or row(). Keep markup separate from user input.
  private static final class Page {

    private final StringBuilder html = new StringBuilder(
      """
      <!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width">
      <style>
      body{font:15px/1.65 sans-serif;max-width:1080px;margin:3% auto;padding:0 20px;color:#172c50}
      h1,h2{color:#194eae}table{width:100%;border-collapse:collapse;margin:15px 0}
      td,th{padding:8px;text-align:left;border:1px solid #d6dfef;white-space:pre-line;overflow-wrap:anywhere}
      th{background:#eef4ff}tr:nth-child(even){background:#f8faff}small{color:#526885}
      @media print{tr{break-inside:avoid}body{margin:0;padding:0}}
      </style><title>"""
    );
    private boolean table;

    Page(String title) {
      html.append(title).append("</title></head><body>");
      text("h1", title);
      text("small", "生成于 " + LocalDateTime.now().withNano(0));
    }

    void closeTable() {
      if (table) html.append("</table>");
      table = false;
    }

    void text(String tag, String value) {
      closeTable();
      html.append("<").append(tag).append(">").append(HtmlUtils.htmlEscape(value)).append("</").append(tag).append(">");
    }

    void title(String title) {
      text("h2", title);
    }

    void note(String text) {
      text("p", text);
    }

    void headers(Object... labels) {
      closeTable();
      html.append("<table>");
      row(labels);
    }

    void row(Object... values) {
      String tag = table ? "td" : "th";
      html.append("<tr>");
      for (Object value : values)
        html
          .append("<")
          .append(tag)
          .append(">")
          .append(HtmlUtils.htmlEscape(Objects.toString(value, "—")))
          .append("</")
          .append(tag)
          .append(">");
      html.append("</tr>");
      table = true;
    }

    void problems(String title, List<Conflict> rows) {
      title(title);
      headers("级别", "说明", "来源");
      for (var c : rows) row(c.severity().equals("ERROR") ? "规则冲突" : "待核实", c.message(), source(c.source(), c.sourcePage()));
    }

    void coverage(Coverage c) {
      if (c == null || c.courses() == 0) return;
      note("先修覆盖 " + c.linkedCourses() + " / " + c.courses() + " 门课程，共 " + c.boundEdges() + " 条已绑定关系，" +
        c.unresolved() + " 条待绑定。" + (c.boundEdges() == 0
          ? "本版缺少可检查关系，无法判断先修顺序。" : "未覆盖课程的先修顺序需另行核实。"));
    }

    void impact(String name, List<ImpactNode> nodes) {
      text("h3", name);
      headers("后续课程", "关联路径", "原因", "顺序检查");
      for (var n : nodes) row(n.name(), String.join(" → ", n.pathNames()), n.reason(), n.orderConflict() ? "存在规则冲突" : "无已识别冲突，仍需复核");
    }

    void credits(String title, String left, String right, CreditSummary a, CreditSummary b) {
      title(title);
      headers("学期", left, right, "差值");
      for (int i = 0; i <= 8; i++) {
        var x = i == 8 ? a.total() : a.semesters().get(i).credits();
        var y = i == 8 ? b.total() : b.semesters().get(i).credits();
        row(i == 8 ? "已分配合计" : i + 1, x, y, y.subtract(x));
      }
    }

    String finish() {
      closeTable();
      return html.append("</body></html>").toString();
    }
  }

  public String report(AnalysisRequest request, String focus) {
    var a = analysis.analyze(request);
    boolean both = a.oldCredits() != null && a.newCredits() != null;
    var page = new Page(both ? "课程变更影响分析报告" : "培养方案课程分析报告");
    var old = request.oldPlanId() == null || request.oldPlanId().isBlank() ? null : catalog.plan(request.oldPlanId());
    var next = catalog.plan(request.newPlanId());
    page.note(old == null ? next.name() : old.name() + " → " + next.name());
    page.title("分析规则与覆盖范围");
    a.rules().forEach(page::note);
    page.note("未绑定先修项　旧版 " + a.unresolvedOld() + " 条，新版 " + a.unresolvedNew() + " 条。附表并非完整先修清单。");
    if (both) {
      page.title("课程差异");
      page.headers("状态", "旧版", "新版", "变化", "说明");
      for (var c : a.changes())
        page.row(
          status(c.status()) + (c.status().equals("PENDING") ? "" : "\n" + relation(c.correspondenceType())),
          courses(c.oldCourses(), a.oldCredits()),
          courses(c.newCourses(), a.newCredits()),
          String.join("、", c.changes()),
          c.evidence()
        );
      page.note("各版本的先修关系独立检查。重组中的备选条目合计不能当作毕业修读学分要求。");
      page.credits("学期学分对比", "旧版", "新版", a.oldCredits(), a.newCredits());
    } else page.note("跨版本差异需两版课程数据。");
    if (old != null) version(page, old, a.oldCredits(), a.oldConflicts(), a.oldCoverage(), both);
    version(page, next, a.newCredits(), a.newConflicts(), a.newCoverage(), both);
    allocations(page, request.semesterOverrides(), java.util.stream.Stream.of(a.oldCredits(), a.newCredits())
      .filter(Objects::nonNull).flatMap(c -> c.semesters().stream()).toList());
    if (focus != null && !focus.isBlank()) {
      var paths = analysis.impact(request, focus);
      page.title("所选课程影响 · " + catalog.course(focus).name());
      paths.notes().forEach(page::note);
      if (both) {
        page.impact("旧版关联路径", paths.oldImpact());
        page.impact("新版关联路径", paths.newImpact());
      } else page.impact("已绑定的关联路径", paths.oldImpact().isEmpty() ? paths.newImpact() : paths.oldImpact());
    }
    return page.finish();
  }

  private void version(Page page, Plan plan, CreditSummary credits, List<Conflict> conflicts, Coverage coverage, boolean both) {
    page.title(plan.name());
    page.note(plan.source() + " · 毕业学分要求 " + plan.graduationCredits() + " · " + plan.directionRule());
    if (credits == null) {
      page.note("暂无课程数据。");
      return;
    }
    if (!both) {
      page.headers("学期", "已分配学分");
      for (var term : credits.semesters()) page.row(term.semester(), term.credits());
    }
    notes(page, credits);
    page.coverage(coverage);
    page.problems(plan.versionLabel() + " 版顺序检查", conflicts);
  }

  private void notes(Page page, CreditSummary c) {
    page.note(
      c.planId() +
        " 已分配合计 " +
        c.total() +
        "，未分配 " +
        c.unallocatedIds().size() +
        " 门，未选择 " +
        c.unselectedIds().size() +
        " 门，排除 " +
        c.excludedIds().size() +
        " 门。"
    );
    c.warnings().forEach(page::note);
    for (String id : c.unallocatedIds()) page.note("未分配　" + courses(List.of(catalog.course(id)), c));
  }

  private void allocations(Page page, Map<String, Integer> overrides, List<SemesterCredit> semesters) {
    if (overrides == null || overrides.isEmpty()) return;
    boolean first = true;
    for (var term : semesters) for (String id : term.courseIds()) {
      if (!overrides.containsKey(id)) continue;
      if (first) page.title("本次手动分配的学分归属");
      first = false;
      Course c = catalog.course(id);
      String before = Objects.equals(overrides.get(id), term.semester()) ? "" :
        " · 试调前手动归第" + overrides.get(id) + "学期";
      page.note(c.planId() + " · " + c.name() + " · " + time(c.semester(), c.period()) +
        before + allocation(c, term.semester()) + "。开课时间和学分归属分别判断。");
    }
  }

  private static String allocation(Course c, Integer actual) {
    String original = c.creditSemester() == null ? "" : " · 默认学分归第" + c.creditSemester() + "学期";
    return original + (actual == null ? "" : " · 本次计入第" + actual + "学期");
  }

  private void moves(Page page, String title, List<ScheduleMove> moves) {
    page.title(title);
    page.headers("课程", "原文时间", "试调时间", "来源");
    for (var m : moves) {
      Course c = catalog.course(m.courseId());
      if (!c.semester().equals(m.semester()) || !c.period().equals(m.period())) page.row(
        c.name() + "\n" + c.id(), time(c.semester(), c.period()), time(m.semester(), m.period()), source(c.source(), c.sourcePage())
      );
    }
  }

  public String scheduleReport(ScheduleRequest r) {
    var p = schedule.preview(r);
    var page = new Page("课程试调校验报告");
    page.note(
      catalog.plan(r.planId()).name() +
        " · 试调不覆盖原始培养方案。未绑定先修项 " +
        p.unresolved() +
        " 条未参与校验。" +
        rule(r.allowSameSemesterHalves())
    );
    page.coverage(p.coverage());
    page.note("方案数据标记 " + p.planVersion());
    selection(page, "本次选修与方向范围", r.selectedIds());
    moves(page, "课程调整记录", r.moves());
    page.credits("学分比较", "原方案", "试调后", p.beforeCredits(), p.afterCredits());
    page.note("试调后，移动课程的学分按目标学期统计。");
    allocations(page, r.semesterOverrides(), p.afterCredits().semesters());
    notes(page, p.afterCredits());
    page.problems("试调新增问题", p.introduced());
    page.problems("试调消除问题", p.resolved());
    page.problems("试调后全部检查项", p.afterConflicts());
    page.title("选修与重修时间提醒（非强制）");
    page.headers("类型", "说明", "依据");
    for (var t : p.timeWarnings()) page.row(t.kind().equals("EXACT_OVERLAP") ? "已录入时间重叠" : "可能重叠", t.message(), t.evidence());
    timetable(page, r.timetable());
    page.impact("可能受影响的后续课程与路径", p.affected());
    page.note("可达关系表示可能受影响。没有新增冲突不代表已验证全部教学安排。未选课程不计入学分。");
    return page.finish();
  }

  private void timetable(Page page, List<TimetableEntry> entries) {
    page.title("使用者录入的时间依据");
    page.note("精确重叠需明确学期、周次、星期和节次。正常修读的学期随试调移动，重修不重复增加学分。");
    page.headers("课程与类型", "时间", "来源说明");
    for (var t : entries) {
      String kind = t.kind().equals("RETAKE") ? "第" + t.semester() + "学期重修" : "正常修读";
      String when =
        t.weekFrom() == null
          ? (t.kind().equals("RETAKE") ? period(t.period()) : "按方案时间段") + "，精确时间未录入"
          : "第" +
            t.weekFrom() +
            "—" +
            t.weekTo() +
            "周 / " +
            t.weekPattern() +
            " / 星期" +
            t.dayOfWeek() +
            " / 第" +
            t.sectionFrom() +
            "—" +
            t.sectionTo() +
            "节";
      page.row(catalog.course(t.courseId()).name() + " · " + kind, when, t.note());
    }
  }

  public String comparisonReport(CompareRequest r) {
    var data = insights.compare(r);
    var page = new Page("试调方案并排比较报告");
    page.note(r.planId() + " · 当前数据标记 " + data.dataFingerprint());
    page.note(rule(r.allowSameSemesterHalves()) + "。移动课程按目标学期计分。");
    page.coverage(data.coverage());
    data.rules().forEach(page::note);
    var columns = data.scenarios();
    page.headers(metric(columns, "指标", ScenarioMetrics::name));
    page.row(metric(columns, "调整课程数", ScenarioMetrics::movedCourses));
    boolean checked = data.coverage().boundEdges() > 0;
    page.row(metric(columns, "新增明确冲突", s -> checked ? s.introducedErrors() : "—"));
    page.row(metric(columns, "消除明确冲突", s -> checked ? s.resolvedErrors() : "—"));
    page.row(metric(columns, "时间待核实项", s -> checked ? s.reviewCount() : "—"));
    page.row(metric(columns, "非强制时间提醒", ScenarioMetrics::reminderCount));
    page.row(metric(columns, "最高学期学分", ScenarioMetrics::maximumCredits));
    page.row(metric(columns, "学分标准差", ScenarioMetrics::creditDeviation));
    page.row(metric(columns, "未分配课程数", ScenarioMetrics::unallocatedCount));
    for (int i = 0; i < 8; i++) {
      int term = i;
      page.row(metric(columns, "第" + (i + 1) + "学期", s -> s.semesters().get(term).credits()));
    }
    selection(page, "共同选修与方向范围", data.selectedIds());
    allocations(page, r.semesterOverrides(), columns.get(0).semesters());
    for (var s : columns) {
      if (s.id().equals("baseline")) continue;
      if (s.moves().isEmpty()) page.note(s.name() + " · 当前无有效调整。");
      else moves(page, s.name() + " · 调整明细", s.moves());
    }
    timetable(page, data.timetable());
    for (var s : columns) page.problems(s.name() + " · 检查项", s.problems());
    return page.finish();
  }

  private void selection(Page page, String title, List<String> ids) {
    page.title(title);
    page.note(ids.isEmpty() ? "无" :
      ids.stream().map(id -> catalog.course(id).name() + "（" + id + "）").collect(Collectors.joining("、")));
  }

  private static Object[] metric(List<ScenarioMetrics> columns, String name, Function<ScenarioMetrics, ?> read) {
    Object[] row = new Object[columns.size() + 1];
    row[0] = name;
    for (int i = 0; i < columns.size(); i++) row[i + 1] = read.apply(columns.get(i));
    return row;
  }

  public String revisionReport(Revision.Detail d) {
    var page = new Page("培养方案修订对比报告");
    var e = d.entry();
    var r = d.review();
    page.note("基线　" + d.baseline().label() + " · 快照建立于 " + e.createdAt());
    page.note("修订方案　" + e.name() + " · " + e.id() + " · " + (e.finalizedAt() == null ? "草稿" : "已定版于 " + e.finalizedAt()));
    if (d.baseline().trial() != null) {
      page.note("由课程试调创建 · 原方案数据标记 " + d.baseline().trial().planVersion() + "。个人上课时间和重修提醒未写入培养方案。");
      var overrides = d.baseline().trial().semesterOverrides();
      for (var c : d.baseline().data().courses()) {
        if (overrides.containsKey(c.id())) page.note("基线重算时的手动学分归属　" + c.name() + "（" + c.id() + "）" +
          " 第" + overrides.get(c.id()) + "学期。仅纳入本次修读范围的课程计分。");
      }
    }
    page.note(rule(d.draft().allowSameSemesterHalves()) + "。基线与修订按本次选课范围和检查规则统一计算。");
    page.coverage(r.coverage());
    changes(page, "课程变更", r.courses());
    changes(page, "先修关系变更", r.prerequisites());
    if (d.baseline().parentCredits() != null) {
      page.credits("父稿定版时与本次重算的差异", "父稿定版时", "按本次选课重算", d.baseline().parentCredits(), r.beforeCredits());
      page.note("父稿定版值保留当时的选课。删除或取消选择选修课会改变重算基线，父稿记录保持不变。");
    }
    page.credits("学期学分 · 同口径对比", "基线重算", "修订", r.beforeCredits(), r.afterCredits());
    var ids = new HashSet<>(d.draft().selectedIds());
    var names = d
      .draft()
      .courses()
      .stream()
      .filter(c -> c.included() && !c.selectionGroup().equals("REQUIRED") && ids.contains(c.id()))
      .map(Course::name)
      .collect(Collectors.joining("、"));
    page.note("纳入统计的选修或方向课程　" + (names.isEmpty() ? "无" : names));
    page.problems("阻止定版的检查项", r.blockers());
    page.problems("新增检查项", r.introduced());
    page.problems("已消除检查项", r.resolved());
    page.title("待核实项与学分提示");
    if (r.warnings().isEmpty()) page.note("当前规则下无提示。");
    r.warnings().forEach(page::note);
    if (!r.impacts().isEmpty()) page.title("可能受影响的后续课程");
    for (var i : r.impacts()) page.impact(i.scope() + " · " + i.course(), i.paths());
    return page.finish();
  }

  private static void changes(Page page, String title, List<Revision.ItemChange> items) {
    page.title(title + "（" + items.size() + " 项）");
    if (items.isEmpty()) {
      page.note("无变更。");
      return;
    }
    page.headers("项目", "变更", "字段", "基线", "修订");
    for (var item : items)
      for (var f : item.fields()) page.row(item.name() + " · " + item.id(), status(item.status()), f.field(), f.before(), f.after());
  }

  private static String rule(boolean allow) {
    return allow ? "允许同学期上半至下半衔接" : "先修必须安排在更早学期";
  }

  private static String source(String name, int page) {
    return name + (page > 0 ? " 第" + page + "页" : "");
  }

  private static String time(String sem, String period) {
    return (sem.isBlank() ? "开课学期未注明" : "第" + sem + "学期") + " · " + period(period);
  }

  static String period(String s) {
    return switch (s) {
      case "FIRST" -> "上半学期";
      case "SECOND" -> "下半学期";
      case "FULL" -> "全学期";
      default -> "未注明时间段";
    };
  }

  private static String courses(List<Course> list, CreditSummary credits) {
    if (list.isEmpty()) return "—";
    return list
      .stream()
      .map(
        c ->
          c.name() +
          "\n" +
          c.credits() +
          "学分 · " +
          time(c.semester(), c.period()) +
          (c.creditSemester() == null && c.semester().length() == 1 ? "" :
            allocation(c, credits.semesters().stream().filter(t -> t.courseIds().contains(c.id()))
              .map(SemesterCredit::semester).findFirst().orElse(null))) +
          "\n" +
          source(c.source(), c.sourcePage())
      )
      .collect(Collectors.joining("\n\n"));
  }

  private static String status(String s) {
    return switch (s) {
      case "ADDED" -> "目录新增";
      case "REMOVED" -> "目录移除";
      case "CHANGED" -> "已变更";
      case "UNCHANGED" -> "无已识别字段变化";
      default -> "未建立对应";
    };
  }

  private static String relation(String s) {
    return switch (s) {
      case "MERGE" -> "理论与实践整合";
      case "SPLIT" -> "独立设课拆分";
      case "RESTRUCTURED" -> "课程或系列重组";
      case "RENAME" -> "名称或课内安排调整";
      case "ADDED" -> "目录新增";
      case "REMOVED" -> "目录移除";
      default -> "同名对应";
    };
  }
}
