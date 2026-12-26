package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;
import static cn.edu.curriculum.Revision.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.springframework.stereotype.Service;

@Service
class RevisionAnalysis {

  private record Snapshot(Dependencies graph, Map<String, Prerequisite> edges, List<Conflict> checks, CreditSummary credits) {}

  private static Snapshot snapshot(Plan plan, Draft data, Draft settings, Map<String, Integer> overrides) {
    var w = new Workspace(List.of(plan), data.courses(), data.prerequisites(), List.of());
    var graph = new Dependencies(w, plan.id());
    var checks = graph.check(graph.courses, settings.allowSameSemesterHalves(), null);
    for (var e : data.prerequisites()) {
      if (!e.enabled()) continue;
      boolean missing = (e.fromId() != null && !graph.courses.containsKey(e.fromId())) || (e.toId() != null && !graph.courses.containsKey(e.toId()));
      if (!missing && e.fromId() != null && e.toId() != null) continue;
      String message = missing ? "引用的课程已移除，请重新绑定或停用这条关系。" : "先修关系尚未完全绑定。";
      checks.add(
        new Conflict(
          e.id(),
          plan.id(),
          missing ? "MISSING_COURSE" : "UNBOUND",
          missing ? "ERROR" : "REVIEW",
          e.fromId(),
          e.toId(),
          e.fromName() + " → " + e.toName() + "：" + message,
          e.source(),
          e.sourcePage()
        )
      );
    }
    var selected = settings.selectedIds().stream().filter(graph.courses::containsKey).toList();
    var credits = Credits.calculate(data.courses(), plan.id(), selected, overrides);
    Map<String, Prerequisite> edges = new LinkedHashMap<>();
    data.prerequisites().forEach(e -> edges.put(e.id(), e));
    return new Snapshot(graph, edges, checks, credits);
  }

  Review review(Baseline baseline, Draft draft) {
    var before = snapshot(baseline.plan(), baseline.data(), draft,
      baseline.trial() == null ? Map.of() : baseline.trial().semesterOverrides());
    var after = snapshot(baseline.plan(), draft, draft, Map.of());
    var courses = diff(before.graph.courses, after.graph.courses, Course::name, this::courseFields);
    var edges = diff(before.edges, after.edges, e -> e.fromName() + " → " + e.toName(), this::edgeFields);
    var warnings = new ArrayList<>(after.credits.warnings());
    var coverage = after.graph.coverage();
    if (coverage.boundEdges() == 0) warnings.add("缺少可检查关系，先修顺序需由教师另行核实。");
    var blockers = new ArrayList<Conflict>();
    for (var check : after.checks) {
      if (check.severity().equals("ERROR")) blockers.add(check);
      else warnings.add(check.message());
    }
    var impacts = new ArrayList<CourseImpact>();
    impacts.addAll(impacts(before, courses, edges, "基线方案"));
    impacts.addAll(impacts(after, courses, edges, "修订方案"));
    return new Review(
      courses,
      edges,
      before.credits,
      after.credits,
      blockers,
      Trial.difference(after.checks, before.checks),
      Trial.difference(before.checks, after.checks),
      warnings,
      impacts,
      coverage
    );
  }

  private List<CourseImpact> impacts(Snapshot source, List<ItemChange> courses, List<ItemChange> edges, String scope) {
    var roots = new LinkedHashSet<String>();
    courses.forEach(change -> roots.add(change.id()));
    for (var change : edges) {
      var edge = source.edges.get(change.id());
      if (edge != null) roots.add(edge.fromId());
    }
    var result = new ArrayList<CourseImpact>();
    for (String id : roots) {
      var c = source.graph.courses.get(id);
      if (c == null) continue;
      var change = new Change(id, "CHANGED", c, c, List.of(), "");
      var paths = source.graph.downstream(List.of(c), change, source.checks);
      if (!paths.isEmpty()) result.add(new CourseImpact(c.name(), scope, paths));
    }
    return result;
  }

  private static <T> List<ItemChange> diff(
    Map<String, T> before,
    Map<String, T> after,
    Function<T, String> name,
    Function<T, Map<String, String>> fields
  ) {
    Set<String> ids = new LinkedHashSet<>(before.keySet());
    ids.addAll(after.keySet());
    List<ItemChange> result = new ArrayList<>();
    for (String id : ids) {
      T old = before.get(id);
      T next = after.get(id);
      if (old != null && old.equals(next)) continue;
      Map<String, String> oldFields = old == null ? Map.of() : fields.apply(old);
      Map<String, String> newFields = next == null ? Map.of() : fields.apply(next);
      List<FieldChange> differences = new ArrayList<>();
      for (String key : (next == null ? oldFields : newFields).keySet()) {
        String a = oldFields.getOrDefault(key, "");
        String b = newFields.getOrDefault(key, "");
        if (!a.equals(b)) differences.add(new FieldChange(key, a, b));
      }
      if (old == null || next == null || !differences.isEmpty()) {
        String status = old == null ? "ADDED" : next == null ? "REMOVED" : "CHANGED";
        result.add(new ItemChange(id, name.apply(next == null ? old : next), status, differences));
      }
    }
    return result;
  }

  private Map<String, String> courseFields(Course c) {
    Map<String, String> fields = new LinkedHashMap<>();
    fields.put("名称", c.name());
    fields.put("代码", c.code());
    fields.put("学分", c.credits().stripTrailingZeros().toPlainString());
    fields.put("开课学期", c.semester());
    fields.put("时间段", ReportService.period(c.period()));
    fields.put("修读分组", c.selectionGroup());
    fields.put("模块", c.module());
    fields.put("计入学分", c.included() ? "是" : "否");
    fields.put("学分归属学期", c.creditSemester() == null ? "" : c.creditSemester().toString());
    fields.put("来源", c.source());
    fields.put("来源页码", c.sourcePage() == 0 ? "" : String.valueOf(c.sourcePage()));
    fields.put("备注", c.note());
    return fields;
  }

  private Map<String, String> edgeFields(Prerequisite e) {
    Map<String, String> fields = new LinkedHashMap<>();
    fields.put("先修课程编号", e.fromId() == null ? "" : e.fromId());
    fields.put("后续课程编号", e.toId() == null ? "" : e.toId());
    fields.put("先修名称", e.fromName());
    fields.put("后续名称", e.toName());
    fields.put("状态", e.enabled() ? "启用" : "停用");
    fields.put("来源", e.source());
    fields.put("来源页码", e.sourcePage() == 0 ? "" : String.valueOf(e.sourcePage()));
    fields.put("备注", e.note());
    return fields;
  }
}
