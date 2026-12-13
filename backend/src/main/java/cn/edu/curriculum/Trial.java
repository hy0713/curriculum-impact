package cn.edu.curriculum;

import static cn.edu.curriculum.CatalogService.require;
import static cn.edu.curriculum.Model.*;

import java.util.*;
import java.util.stream.Collectors;

/** Request-local state. Candidate positions share validated inputs and the original graph. */
final class Trial {

  final ScheduleRequest request;
  final Dependencies graph;
  final Map<String, Course> times;
  final Map<String, ScheduleMove> moves = new LinkedHashMap<>();
  final List<Conflict> before;
  private final CreditSummary credits;
  private final TimetableService timetable;

  Trial(Workspace w, ScheduleRequest r, TimetableService timetable) {
    require(r != null, "请提供试调设置");
    require(
      w
        .plans()
        .stream()
        .anyMatch(p -> p.id().equals(r.planId())),
      "培养方案不存在"
    );
    request = r;
    graph = new Dependencies(w, r.planId());
    this.timetable = timetable;
    timetable.validate(graph.courses, r);
    for (var m : r.moves()) {
      require(m != null, "调整记录不能为空");
      require(graph.courses.containsKey(m.courseId()), "试调引用的课程不存在或不属于当前版本：" + m.courseId());
      require(m.semester() != null && m.semester().matches("[1-8]"), "拖动后的课程须明确安排在第1—8学期");
      require(m.period() != null && Set.of("FIRST", "SECOND", "FULL", "UNKNOWN").contains(m.period()), "时间段格式不正确");
      require(moves.put(m.courseId(), m) == null, "同一课程不能有两条调整记录");
    }
    moves.values().removeIf(this::unchanged);
    times = new LinkedHashMap<>(graph.courses);
    apply(moves);
    before = graph.check(graph.courses, r.allowSameSemesterHalves(), null);
    credits = Credits.calculate(List.copyOf(graph.courses.values()), r.planId(), r.selectedIds(), r.semesterOverrides());
  }

  boolean unchanged(ScheduleMove m) {
    Course c = graph.courses.get(m.courseId());
    return c.semester().equals(m.semester()) && c.period().equals(m.period());
  }

  void place(ScheduleMove m) {
    Course c = graph.courses.get(m.courseId());
    times.put(
      c.id(),
      unchanged(m)
        ? c
        : new Course(
            c.id(),
            c.planId(),
            c.code(),
            c.name(),
            c.credits(),
            m.semester(),
            m.period(),
            c.selectionGroup(),
            c.module(),
            c.included(),
            Integer.valueOf(m.semester()),
            c.source(),
            c.sourcePage(),
            c.note()
          )
    );
  }

  void apply(Map<String, ScheduleMove> state) {
    times.putAll(graph.courses);
    state.values().forEach(this::place);
  }

  List<Conflict> problems(String focus) {
    return graph.check(times, request.allowSameSemesterHalves(), focus);
  }

  List<TimeWarning> warnings() {
    return timetable.warnings(times, request);
  }

  static List<Conflict> difference(List<Conflict> first, List<Conflict> second) {
    record Key(String id, String kind, String severity, String from, String to) {
      Key(Conflict c) {
        this(c.id(), c.kind(), c.severity(), c.fromId(), c.toId());
      }
    }
    var known = second.stream().map(Key::new).collect(Collectors.toSet());
    return first
      .stream()
      .filter(c -> !known.contains(new Key(c)))
      .toList();
  }

  SchedulePreview preview(boolean impact) {
    var courses = List.copyOf(times.values());
    var initial = timetable.warnings(graph.courses, request);
    if (moves.isEmpty()) return new SchedulePreview(
      courses,
      before,
      before,
      List.of(),
      List.of(),
      credits,
      credits,
      List.of(),
      graph.unresolved,
      initial,
      initial
    );
    var after = problems(null);
    var paths = new ArrayList<ImpactNode>();
    if (impact) for (String id : moves.keySet()) {
      var change = new Change("trial-" + id, "CHANGED", graph.courses.get(id), times.get(id), List.of("开课时间调整"), "试调");
      paths.addAll(graph.downstream(List.of(times.get(id)), change, after));
    }
    var allocation = new HashMap<>(request.semesterOverrides());
    moves.keySet().forEach(allocation::remove);
    var updated = Credits.calculate(courses, request.planId(), request.selectedIds(), allocation);
    return new SchedulePreview(
      courses,
      before,
      after,
      difference(after, before),
      difference(before, after),
      credits,
      updated,
      paths,
      graph.unresolved,
      initial,
      warnings()
    );
  }
}
