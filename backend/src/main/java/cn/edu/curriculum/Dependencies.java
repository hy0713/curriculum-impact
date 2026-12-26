package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;

import java.util.*;
import java.util.stream.Collectors;

/** A single plan's topology. Moving a course changes time checks, never arcs or cycles. */
final class Dependencies {

  final Map<String, Course> courses = new LinkedHashMap<>();
  final List<Prerequisite> edges = new ArrayList<>();
  final Set<String> unbound = new HashSet<>();
  private final Map<String, List<String>> out = new HashMap<>();
  final List<Conflict> cycles = new ArrayList<>();
  int unresolved;

  Dependencies(Workspace data, String plan) {
    for (Course c : data.courses()) if (c.planId().equals(plan)) courses.put(c.id(), c);
    Map<String, Integer> degree = new HashMap<>();
    for (Prerequisite e : data.prerequisites()) {
      if (!e.enabled() || !e.planId().equals(plan)) continue;
      if (!courses.containsKey(e.fromId()) || !courses.containsKey(e.toId())) {
        unresolved++;
        unbound.add(e.fromId());
        unbound.add(e.toId());
        continue;
      }
      edges.add(e);
      out.computeIfAbsent(e.fromId(), k -> new ArrayList<>()).add(e.toId());
      degree.merge(e.toId(), 1, Integer::sum);
    }
    // Kahn removes the acyclic prefix. Only residual vertices can have return paths.
    var queue = new ArrayDeque<String>();
    for (String id : out.keySet()) if (!degree.containsKey(id)) queue.add(id);
    while (!queue.isEmpty()) {
      for (String id : successors(queue.remove())) if (degree.merge(id, -1, Integer::sum) == 0) queue.add(id);
    }
    degree.values().removeIf(n -> n == 0);
    for (String id : degree.keySet()) {
      var path = cycle(id);
      if (path != null) cycles.add(
        new Conflict("cycle-" + id, plan, "CYCLE", "ERROR", id, id, "先修关系成环：" + String.join(" → ", names(path)), "已绑定的先修关系", 0)
      );
    }
  }

  private List<String> successors(String id) {
    return out.getOrDefault(id, List.of());
  }

  Coverage coverage() {
    var linked = new HashSet<String>();
    for (Prerequisite edge : edges) {
      linked.add(edge.fromId());
      linked.add(edge.toId());
    }
    return new Coverage(courses.size(), linked.size(), edges.size(), unresolved);
  }

  int incidentCount(String id) {
    return (int) edges.stream().filter(e -> id.equals(e.fromId()) || id.equals(e.toId())).count();
  }

  private List<String> names(List<String> path) {
    return path
      .stream()
      .map(id -> courses.get(id).name())
      .toList();
  }

  private List<String> cycle(String root) {
    var parents = new HashMap<String, String>();
    var queue = new ArrayDeque<>(List.of(root));
    while (!queue.isEmpty()) {
      String from = queue.remove();
      for (String to : successors(from)) {
        if (root.equals(to)) {
          var path = new LinkedList<String>();
          path.add(root);
          for (String id = from; id != null; id = parents.get(id)) path.addFirst(id);
          return path;
        }
        if (parents.putIfAbsent(to, from) == null) queue.add(to);
      }
    }
    return null;
  }

  List<Conflict> check(Map<String, Course> times, boolean halves, String focus) {
    var result = new ArrayList<Conflict>();
    for (Prerequisite e : edges) {
      if (focus != null && !focus.equals(e.fromId()) && !focus.equals(e.toId())) continue;
      var a = times.get(e.fromId());
      var b = times.get(e.toId());
      String level = AnalysisService.order(a, b, halves);
      if (!level.equals("OK")) result.add(
        new Conflict(
          e.id(),
          e.planId(),
          "ORDER",
          level,
          a.id(),
          b.id(),
          label(a) + "→ " + label(b) + "：" + (level.equals("ERROR") ? "先修完成时间未早于后续课程开始时间" : "时间信息不足或区间重叠，需要核实"),
          e.source(),
          e.sourcePage()
        )
      );
    }
    for (Conflict c : cycles) if (focus == null || focus.equals(c.fromId())) result.add(c);
    return result;
  }

  private static String label(Course c) {
    String period = switch (c.period()) {
      case "FIRST" -> "上半";
      case "SECOND" -> "下半";
      case "FULL" -> "全学期";
      default -> "，时间段未注明";
    };
    return c.name() + "（第" + (c.semester().isEmpty() ? "?" : c.semester()) + "学期" + period + "）";
  }

  List<ImpactNode> downstream(List<Course> roots, Change change, List<Conflict> issues) {
    var errors = issues
      .stream()
      .filter(c -> c.severity().equals("ERROR"))
      .map(Conflict::toId)
      .collect(Collectors.toSet());
    String reason = change.status().equals("REMOVED")
      ? "旧版课程删除后，需复核该路径所依赖的基础是否由其他课程承接。"
      : change.changes().contains("开课时间调整")
        ? "开课时间调整后，需核查该路径上的先后安排。"
        : change.changes().contains("学分调整")
          ? "存在教学依赖；仅学分变化不能证明其开课顺序冲突。"
          : "存在依赖关联，是否需要调整应结合变更内容判断。";
    var paths = new HashMap<String, List<String>>();
    var queue = new ArrayDeque<String>();
    for (Course root : roots) {
      paths.put(root.id(), List.of(root.id()));
      queue.add(root.id());
    }
    var result = new ArrayList<ImpactNode>();
    while (!queue.isEmpty()) {
      String from = queue.remove();
      for (String to : successors(from)) {
        if (paths.containsKey(to)) continue;
        var path = new ArrayList<>(paths.get(from));
        path.add(to);
        paths.put(to, path);
        queue.add(to);
        Course c = courses.get(to);
        int distance = path.size() - 1;
        result.add(
          new ImpactNode(to, c.name(), c.planId(), distance, path, names(path), "通过" + distance + "级先修关系关联；" + reason, errors.contains(to))
        );
      }
    }
    return result;
  }
}
