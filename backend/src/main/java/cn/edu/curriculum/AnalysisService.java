package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public record AnalysisService(Store store, CatalogService catalog) {
  public static String normalize(String s) {
    return s.replaceAll("\\s+", "").replace('（', '(').replace('）', ')').toLowerCase(Locale.ROOT);
  }

  public List<Candidate> candidates(String oldPlan, String newPlan) {
    return candidates(store.workspace(), oldPlan, newPlan);
  }

  private List<Candidate> candidates(Workspace w, String oldPlan, String newPlan) {
    List<Mapping> mappings = pairMappings(w, oldPlan, newPlan);
    Set<String> usedOld = mappings.stream().map(Mapping::oldCourseId).filter(Objects::nonNull).collect(Collectors.toSet());
    Set<String> usedNew = mappings.stream().map(Mapping::newCourseId).filter(Objects::nonNull).collect(Collectors.toSet());
    w.correspondences()
      .stream()
      .filter(g -> g.oldPlanId().equals(oldPlan) && g.newPlanId().equals(newPlan) && !g.status().equals("REJECTED"))
      .forEach(g -> {
        usedOld.addAll(g.oldCourseIds());
        usedNew.addAll(g.newCourseIds());
      });
    var old = forPlan(w, oldPlan)
      .stream()
      .filter(c -> !usedOld.contains(c.id()))
      .toList();
    var next = forPlan(w, newPlan)
      .stream()
      .filter(c -> !usedNew.contains(c.id()))
      .toList();
    return match(old, next);
  }

  static List<Candidate> match(List<Course> old, List<Course> next) {
    Function<Course, String> name = c -> normalize(c.name());
    var left = unique(old, name);
    var right = unique(next, name);
    var oldCodes = unique(old, Course::code);
    var newCodes = unique(next, Course::code);
    var results = new ArrayList<Candidate>();
    for (Course c : old) {
      String key = name.apply(c);
      if (left.containsKey(key) && right.containsKey(key)) results.add(
        new Candidate(c.id(), right.get(key), "HIGH", "两版课程名称一致；等待人工确认")
      );
      else if (!c.code().isBlank() && oldCodes.containsKey(c.code()) && newCodes.containsKey(c.code())) results.add(
        new Candidate(c.id(), newCodes.get(c.code()), "REVIEW", "课程代码一致但名称不同；可能更名或代码复用，必须核对")
      );
    }
    return results;
  }

  private static Map<String, String> unique(List<Course> courses, Function<Course, String> key) {
    var index = new HashMap<String, String>();
    for (Course c : courses) index.merge(key.apply(c), c.id(), (a, b) -> "");
    index.values().removeIf(String::isEmpty);
    return index;
  }

  public List<Change> changes(Workspace w, String oldPlan, String newPlan) {
    Map<String, Course> byId = w.courses().stream().collect(Collectors.toMap(Course::id, Function.identity()));
    Set<String> used = new HashSet<>();
    List<Change> out = new ArrayList<>();
    for (Mapping m : pairMappings(w, oldPlan, newPlan)) {
      Course a = byId.get(m.oldCourseId()),
        b = byId.get(m.newCourseId());
      if (a != null) used.add(a.id());
      if (b != null) used.add(b.id());
      List<String> flags = a == null || b == null ? List.of() : differences(List.of(a), List.of(b), "EQUIVALENT");
      String status = a == null ? "ADDED" : b == null ? "REMOVED" : flags.isEmpty() ? "UNCHANGED" : "CHANGED";
      out.add(new Change(m.id(), status, a, b, flags, m.note()));
    }
    for (Correspondence g : w.correspondences()) {
      if (!g.oldPlanId().equals(oldPlan) || !g.newPlanId().equals(newPlan) || g.status().equals("REJECTED")) continue;
      List<String> ids = new ArrayList<>(g.oldCourseIds());
      ids.addAll(g.newCourseIds());
      // 显式人工旧接口对应优先；一个组被部分覆盖时，不默默把剩余课程当作已合并。
      if (ids.stream().anyMatch(used::contains) || ids.stream().anyMatch(id -> !byId.containsKey(id))) continue;
      used.addAll(ids);
      List<Course> a = g.oldCourseIds().stream().map(byId::get).toList(),
        b = g.newCourseIds().stream().map(byId::get).toList();
      List<String> flags = differences(a, b, g.type());
      String status = a.isEmpty() ? "ADDED" : b.isEmpty() ? "REMOVED" : flags.isEmpty() ? "UNCHANGED" : "CHANGED";
      out.add(
        new Change(
          g.id(),
          status,
          a.isEmpty() ? null : a.get(0),
          b.isEmpty() ? null : b.get(0),
          flags,
          g.note(),
          a,
          b,
          g.type(),
          g.status(),
          g.confidence(),
          g.evidence()
        )
      );
    }
    for (Course c : w.courses())
      if ((c.planId().equals(oldPlan) || c.planId().equals(newPlan)) && !used.contains(c.id())) out.add(
        new Change(
          "pending-" + c.id(),
          "PENDING",
          c.planId().equals(oldPlan) ? c : null,
          c.planId().equals(newPlan) ? c : null,
          List.of(),
          "尚未确认对应关系，不能据此直接判定新增或删除；疑似合并请在备注保留说明。"
        )
      );
    return out;
  }

  private static List<String> differences(List<Course> a, List<Course> b, String type) {
    var flags = new ArrayList<String>();
    if (a.isEmpty() || b.isEmpty()) return flags;
    switch (type) {
      case "MERGE" -> flags.add("理论与实践整合");
      case "SPLIT" -> flags.add("独立设课拆分");
      case "RESTRUCTURED" -> flags.add("课程或系列重组");
    }
    if (differs(a, b, Course::name)) flags.add("名称调整");
    if (differs(a, b, Course::code)) flags.add("代码调整");
    if (sum(a).compareTo(sum(b)) != 0) flags.add(type.equals("RESTRUCTURED") ? "组内条目学分合计变化" : "学分调整");
    if (a.size() == 1 && b.size() == 1) compareCourseTime(a.get(0), b.get(0), flags);
    else if (differs(a, b, c -> c.semester() + c.period())) flags.add("开课时间调整");
    if (
      !a
        .stream()
        .map(Course::creditSemester)
        .filter(Objects::nonNull)
        .toList()
        .equals(b.stream().map(Course::creditSemester).filter(Objects::nonNull).toList())
    ) flags.add("学分归属学期调整");
    if (differs(a, b, c -> c.selectionGroup() + c.included())) flags.add("修读分组或计入口径调整");
    return flags;
  }

  private static BigDecimal sum(List<Course> courses) {
    return courses.stream().map(Course::credits).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private static boolean differs(List<Course> a, List<Course> b, Function<Course, ?> field) {
    if (a.size() != b.size()) return true;
    for (int i = 0; i < a.size(); i++) if (!Objects.equals(field.apply(a.get(i)), field.apply(b.get(i)))) return true;
    return false;
  }

  private static void compareCourseTime(Course old, Course next, List<String> flags) {
    boolean periodChanged = !old.period().equals(next.period());
    boolean hasBothPeriods = !old.period().equals("UNKNOWN") && !next.period().equals("UNKNOWN");
    if (!old.semester().equals(next.semester()) || (periodChanged && hasBothPeriods)) {
      flags.add("开课时间调整");
    }
    if (periodChanged && !hasBothPeriods) flags.add("行课时间段标注变化");
  }

  public Analysis analyze(AnalysisRequest r) {
    validateComparison(r);
    Workspace w = store.slice(r.oldPlanId(), r.newPlanId());
    boolean hasOld = hasCourses(w, r.oldPlanId()),
      hasNew = hasCourses(w, r.newPlanId());
    boolean comparable = (hasOld && hasNew) || hasRecordedComparison(w, r);
    List<String> rules = new ArrayList<>(
      List.of(
        "先修关系依据方案附表，来源页码与原文名称保留；未绑定项不参与图遍历，结果覆盖范围有限。",
        r.allowSameSemesterHalves()
          ? "当前允许同学期上半课程衔接下半课程；这是可切换的分析规则，尚非教师确认结论。"
          : "当前要求先修课程在更早学期完成；同学期上半至下半也提示顺序冲突。",
        "同学期缺少时间段、跨学期区间重叠时提示待核实；明确逆序才列为顺序冲突。",
        "必修课加所选方向与选修课计学分；排除项不计；尚未分配的区间课程单列，已有归属按课程记录统计。",
        "图可达仅表示可能受影响，不代表教学质量下降或一定存在冲突；学分变化不自动改变下游课程学分。"
      )
    );
    if (!comparable) rules.add("当前仅对已录入课程的版本统计学分和检查先修，跨版本差异需两版课程数据。");
    return new Analysis(
      comparable ? changes(w, r.oldPlanId(), r.newPlanId()) : List.of(),
      comparable ? candidates(w, r.oldPlanId(), r.newPlanId()) : List.of(),
      hasOld ? conflicts(w, r.oldPlanId(), r.allowSameSemesterHalves()) : List.of(),
      hasNew ? conflicts(w, r.newPlanId(), r.allowSameSemesterHalves()) : List.of(),
      hasOld || comparable ? credits(w, r.oldPlanId(), safe(r.oldSelectedIds()), overrides(r)) : null,
      hasNew || comparable ? credits(w, r.newPlanId(), safe(r.newSelectedIds()), overrides(r)) : null,
      hasOld ? unresolved(w, r.oldPlanId()) : 0,
      hasNew ? unresolved(w, r.newPlanId()) : 0,
      rules
    );
  }

  public List<Conflict> conflicts(Workspace w, String plan, boolean halves) {
    // A strict temporal order on every enabled arc proves the graph is acyclic.
    var index = new HashMap<String, Course>();
    for (Course c : w.courses()) if (c.planId().equals(plan)) index.put(c.id(), c);
    for (var e : w.prerequisites()) {
      if (!e.enabled() || !e.planId().equals(plan)) continue;
      var from = index.get(e.fromId());
      var to = index.get(e.toId());
      if (from != null && to != null && !order(from, to, halves).equals("OK")) return checkedGraph(w, plan, halves);
    }
    return List.of();
  }

  private static List<Conflict> checkedGraph(Workspace w, String plan, boolean halves) {
    var graph = new Dependencies(w, plan);
    return graph.check(graph.courses, halves, null);
  }

  static String order(Course a, Course b, boolean allowHalves) {
    if (a.semester().length() == 1 && b.semester().length() == 1) {
      int delta = a.semester().compareTo(b.semester());
      if (delta != 0) return delta < 0 ? "OK" : "ERROR";
      return sameTerm(a, b, allowHalves);
    }
    List<Integer> x = semesters(a.semester()),
      y = semesters(b.semester());
    if (x.isEmpty() || y.isEmpty()) return "REVIEW";
    int xmin = Collections.min(x),
      xmax = Collections.max(x),
      ymin = Collections.min(y),
      ymax = Collections.max(y);
    if (xmax < ymin) return "OK";
    if (xmin > ymax) return "ERROR";
    return x.size() == 1 && y.size() == 1 ? sameTerm(a, b, allowHalves) : "REVIEW";
  }

  private static String sameTerm(Course a, Course b, boolean allowHalves) {
    if (!allowHalves) return "ERROR";
    if (a.period().equals("UNKNOWN") || b.period().equals("UNKNOWN")) return "REVIEW";
    return a.period().equals("FIRST") && b.period().equals("SECOND") ? "OK" : "ERROR";
  }

  public CreditSummary credits(Workspace w, String id, List<String> selection, Map<String, Integer> overrides) {
    return Credits.calculate(forPlan(w, id), id, selection, overrides);
  }

  public Impact impact(AnalysisRequest r, String courseId) {
    validateComparison(r);
    Workspace w = store.workspace();
    Course selected = w
      .courses()
      .stream()
      .filter(c -> c.id().equals(courseId))
      .findFirst()
      .orElseThrow(() -> new IllegalArgumentException("课程不存在：" + courseId));
    CatalogService.require(selected.planId().equals(r.oldPlanId()) || selected.planId().equals(r.newPlanId()), "课程不属于当前比较版本");
    if ((!hasCourses(w, r.oldPlanId()) || !hasCourses(w, r.newPlanId())) && !hasRecordedComparison(w, r)) {
      boolean old = selected.planId().equals(r.oldPlanId());
      Change basis = new Change(courseId, "SINGLE", old ? selected : null, old ? null : selected, List.of(), "");
      var paths = traverse(w, selected, r.allowSameSemesterHalves(), basis);
      return new Impact(courseId, "SINGLE", old ? paths : List.of(), old ? List.of() : paths, List.of("当前只展示所选版本中已绑定的先修路径。"));
    }
    Change change = changes(w, r.oldPlanId(), r.newPlanId())
      .stream()
      .filter(c -> c.oldCourses().contains(selected) || c.newCourses().contains(selected))
      .findFirst()
      .orElseThrow();
    List<String> notes = new ArrayList<>(
      List.of("显示每门可达后续课程的一条最短关联路径；可能存在其他路径。", "只遍历启用且已绑定的关系；没有路径不代表没有实际教学关联。")
    );
    if (change.status().equals("PENDING")) notes.add("当前课程未确认跨版对应，仅展示所选版本的可达范围；不能据此断言另一版没有影响。");
    if (change.changes().contains("学分调整")) notes.add("学分调整影响该课所在学期负担；下游课程仅有依赖关联，其学分不随之自动变化。");
    if (!change.evidence().isBlank()) notes.add("课程对应依据：" + change.evidence());
    if (change.oldCourses().size() > 1 || change.newCourses().size() > 1) notes.add(
      "本项按对应组汇总两版下游路径；两版先修边分别分析，不自动把旧版边复制或转接到新版。"
    );
    return new Impact(
      courseId,
      change.status(),
      groupImpact(w, change.oldCourses(), r.allowSameSemesterHalves(), change),
      groupImpact(w, change.newCourses(), r.allowSameSemesterHalves(), change),
      notes
    );
  }

  private void validateComparison(AnalysisRequest r) {
    Plan next = catalog.plan(r.newPlanId());
    if (r.oldPlanId() == null || r.oldPlanId().isBlank()) return;
    Plan old = catalog.plan(r.oldPlanId());
    CatalogService.require(!old.id().equals(next.id()), "请选择两个不同版本");
    CatalogService.require(old.major().equals(next.major()), "只比较同一专业的两个版本");
  }

  private static boolean hasCourses(Workspace workspace, String planId) {
    return workspace
      .courses()
      .stream()
      .anyMatch(course -> course.planId().equals(planId));
  }

  private static boolean hasRecordedComparison(Workspace w, AnalysisRequest r) {
    return (
      !pairMappings(w, r.oldPlanId(), r.newPlanId()).isEmpty() ||
      w
        .correspondences()
        .stream()
        .anyMatch(group -> group.oldPlanId().equals(r.oldPlanId()) && group.newPlanId().equals(r.newPlanId()) && !group.status().equals("REJECTED"))
    );
  }

  private List<ImpactNode> groupImpact(Workspace w, List<Course> roots, boolean halves, Change change) {
    if (roots.isEmpty()) return List.of();
    var graph = new Dependencies(w, roots.get(0).planId());
    return graph.downstream(roots, change, graph.check(graph.courses, halves, null));
  }

  List<ImpactNode> traverse(Workspace w, Course root, boolean halves, Change change) {
    return groupImpact(w, List.of(root), halves, change);
  }

  static List<Integer> semesters(String raw) {
    if (raw.isEmpty()) return List.of();
    if (raw.length() == 1) return List.of(raw.charAt(0) - '0');
    var terms = new LinkedHashSet<Integer>();
    for (String part : raw.split("/")) {
      int first = part.charAt(0) - '0',
        last = part.charAt(part.length() - 1) - '0';
      if (first > last) return List.of();
      for (int i = first; i <= last; i++) terms.add(i);
    }
    return List.copyOf(terms);
  }

  private static List<Mapping> pairMappings(Workspace w, String a, String b) {
    return w
      .mappings()
      .stream()
      .filter(m -> m.oldPlanId().equals(a) && m.newPlanId().equals(b))
      .toList();
  }

  private static List<Course> forPlan(Workspace w, String id) {
    return w
      .courses()
      .stream()
      .filter(c -> c.planId().equals(id))
      .toList();
  }

  private static int unresolved(Workspace w, String id) {
    return (int) w
      .prerequisites()
      .stream()
      .filter(p -> p.planId().equals(id) && p.enabled() && (p.fromId() == null || p.toId() == null))
      .count();
  }

  private static List<String> safe(List<String> a) {
    return a == null ? List.of() : a;
  }

  private static Map<String, Integer> overrides(AnalysisRequest r) {
    return r.semesterOverrides() == null ? Map.of() : r.semesterOverrides();
  }
}
