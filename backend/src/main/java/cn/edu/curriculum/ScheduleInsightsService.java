package cn.edu.curriculum;

import static cn.edu.curriculum.CatalogService.require;
import static cn.edu.curriculum.Model.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public record ScheduleInsightsService(Store store, ScheduleService schedule, ObjectMapper mapper) {
  public Preflight preflight(PlacementRequest input) {
    var trial = schedule.trial(input.request());
    var root = trial.graph.courses.get(input.courseId());
    require(root != null, "请选择当前版本课程");
    boolean unbound = trial.graph.unbound.contains(root.id());
    int checked = trial.graph.incidentCount(root.id());
    List<Placement> placements = new ArrayList<>();
    for (int sem = 1; sem <= 8; sem++) for (String period : List.of("FIRST", "SECOND", "FULL", "UNKNOWN")) {
      trial.place(new ScheduleMove(root.id(), String.valueOf(sem), period));
      var problems = trial.problems(root.id());
      var reminders = trial
        .warnings()
        .stream()
        .filter(t -> root.id().equals(t.courseId()) || root.id().equals(t.requiredCourseId()))
        .toList();
      String state = problems.stream().anyMatch(c -> c.severity().equals("ERROR")) ? "RED"
        : unbound || !problems.isEmpty() ? "YELLOW" : checked == 0 ? "GRAY" : "GREEN";
      List<String> reasons = new ArrayList<>();
      if (checked == 0) reasons.add("缺少可检查关系，无法判断本位置的先修顺序。");
      else if (problems.isEmpty()) reasons.add("当前已绑定先修规则未发现与本课程直接相关的顺序问题。");
      problems.forEach(c -> reasons.add(c.message()));
      if (unbound) reasons.add("该课程涉及未绑定的先修项，需人工核实。");
      if (!reminders.isEmpty()) reasons.add("另有" + reminders.size() + "条时间重叠提醒，仅提醒，不阻止放置或保存。");
      placements.add(new Placement(String.valueOf(sem), period, state, problems, reminders, reasons));
    }
    return new Preflight(
      root.id(),
      placements,
      "「" + root.name() + "」有 " + checked + " 条可检查关系。" +
      (checked == 0 ? "缺少可检查关系，请补充或绑定先修资料。" : "绿色仅表示已检查的关系没有发现顺序问题。") +
      "时间提醒单列，所有位置均可试调。",
      checked
    );
  }

  public Repairs repairs(RepairRequest input) {
    require(input.maxExtraCourses() >= 1 && input.maxExtraCourses() <= 2, "额外调整范围只能为1或2门课程");
    Trial trial = schedule.trial(input.request());
    require(trial.times.containsKey(input.courseId()), "请选择当前版本课程");
    var targetProblems = Trial.difference(trial.problems(null), trial.before)
      .stream()
      .filter(c -> c.severity().equals("ERROR"))
      .map(Conflict::id)
      .collect(Collectors.toSet());
    if (targetProblems.isEmpty()) return new Repairs(
      List.of(),
      0,
      256,
      "本次试调没有新增的明确先修冲突，无需生成修复建议；待核实项和时间提醒不强制修复。"
    );
    final int limit = 256;
    int evaluated = 0;
    var solutions = new ArrayList<RepairSuggestion>();
    var queue = new PriorityQueue<>(Comparator.comparingInt(State::extra).thenComparingDouble(State::cost));
    var visited = new HashSet<Map<String, ScheduleMove>>();
    queue.add(rank(trial, trial.moves));
    visited.add(trial.moves);
    while (!queue.isEmpty() && evaluated < limit && solutions.size() < 6) {
      State current = queue.remove();
      trial.apply(current.moves());
      evaluated++;
      var problems = trial.problems(null);
      var errors = Trial.difference(problems, trial.before)
        .stream()
        .filter(c -> c.severity().equals("ERROR"))
        .toList();
      Set<String> endpoints = new LinkedHashSet<>();
      for (var c : errors) {
        endpoints.add(c.fromId());
        endpoints.add(c.toId());
      }
      for (var c : problems)
        if (targetProblems.contains(c.id())) {
          endpoints.add(c.fromId());
          endpoints.add(c.toId());
        }
      if (endpoints.isEmpty()) {
        int remaining = countErrors(problems);
        solutions.add(
          new RepairSuggestion(
            "repair-" + solutions.size(),
            List.copyOf(current.moves().values()),
            current.extra(),
            current.moves().size(),
            current.cost(),
            remaining,
            problems.size() - remaining,
            trial.warnings().size(),
            "在当前已绑定规则下消除本次新增的明确先修冲突；相对当前试调再调整" +
              current.extra() +
              "门。原方案或其他现存明确问题仍有" +
              remaining +
              "条，时间重叠仅作提醒。"
          )
        );
        continue;
      }
      if (input.keepSelectedMove()) endpoints.remove(input.courseId());
      else endpoints.add(input.courseId());
      for (String id : endpoints)
        for (int sem = 1; sem <= 8; sem++) for (String period : List.of("FIRST", "SECOND", "FULL")) {
          var next = new LinkedHashMap<>(current.moves());
          var move = new ScheduleMove(id, String.valueOf(sem), period);
          if (trial.unchanged(move)) next.remove(id);
          else next.put(id, move);
          State candidate = rank(trial, next);
          if (candidate.extra() <= input.maxExtraCourses() && visited.add(next)) queue.add(candidate);
        }
    }
    solutions.sort(
      Comparator.comparingInt(RepairSuggestion::additionalCourses)
        .thenComparingDouble(RepairSuggestion::displacement)
        .thenComparingInt(RepairSuggestion::reviewCount)
    );
    return new Repairs(
      solutions,
      evaluated,
      limit,
      "有限候选搜索：最多额外调整" +
        input.maxExtraCourses() +
        "门，最多评估256个候选；" +
        (input.keepSelectedMove() ? "保留所选课程的当前调整。" : "允许再次调整所选课程。") +
        " 不以把冲突变成时间未知来冒充修复，不保证全局最优。建议需点击后应用，时间重叠不会阻止采用。"
    );
  }

  public Comparison compare(CompareRequest input) {
    require(
      input.scenarioIds() != null &&
        !input.scenarioIds().isEmpty() &&
        input.scenarioIds().size() <= 3 &&
        new HashSet<>(input.scenarioIds()).size() == input.scenarioIds().size(),
      "请选择1—3套不同试调方案"
    );
    Workspace base = store.slice(input.planId(), null);
    List<ScenarioMetrics> columns = new ArrayList<>();
    ScheduleRequest common = new ScheduleRequest(
      input.planId(),
      List.of(),
      input.selectedIds(),
      input.semesterOverrides(),
      input.allowSameSemesterHalves(),
      input.timetable()
    );
    var baseline = new Trial(base, common, schedule.timetable());
    columns.add(metrics("baseline", "原方案", baseline));
    List<Scenario> saved = schedule.scenarios();
    for (String id : input.scenarioIds()) {
      Scenario s = saved
        .stream()
        .filter(x -> x.id().equals(id))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("试调方案不存在：" + id));
      require(s.planId().equals(input.planId()), "不能把不同版本的试调方案放在同一组比较");
      try {
        ScheduleRequest stored = mapper.readValue(s.payload(), ScheduleRequest.class);
        ScheduleRequest normalized = withMoves(common, stored.moves());
        columns.add(metrics(s.id(), s.name(), new Trial(base, normalized, schedule.timetable())));
      } catch (JsonProcessingException e) {
        throw new IllegalArgumentException("试调记录格式不正确", e);
      }
    }
    return new Comparison(
      columns,
      List.of(
        "所有方案基于同一份当前原始数据重算。",
        "统一采用页面当前选课范围、学分归属、上下半衔接规则和时间表；保存时不同设置不混入本次比较。",
        "新增/消除数量只计明确先修冲突；待核实项与非强制时间提醒单列。",
        "学分标准差只描述已分配学分的分布，不代表真实学习负担或教学质量；未分配课程可能影响结果。",
        "不生成加权总分或自动决定最佳方案，保留各指标供人工取舍。"
      ),
      store.planVersion(base),
      common.selectedIds(),
      common.timetable(),
      baseline.graph.coverage()
    );
  }

  private static ScenarioMetrics metrics(String id, String name, Trial trial) {
    var p = trial.preview(false);
    BigDecimal max = p.afterCredits().semesters().stream().map(SemesterCredit::credits).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
    double mean = p.afterCredits().total().doubleValue() / 8,
      variance =
        p
          .afterCredits()
          .semesters()
          .stream()
          .mapToDouble(x -> Math.pow(x.credits().doubleValue() - mean, 2))
          .sum() / 8;
    return new ScenarioMetrics(
      id,
      name,
      trial.moves.size(),
      countErrors(p.introduced()),
      countErrors(p.resolved()),
      (int) p
        .afterConflicts()
        .stream()
        .filter(c -> c.severity().equals("REVIEW"))
        .count(),
      p.timeWarnings().size(),
      max,
      Math.round(Math.sqrt(variance) * 100.0) / 100.0,
      p.afterCredits().semesters(),
      p.afterCredits().unallocatedIds().size(),
      p.afterConflicts(),
      List.copyOf(trial.moves.values())
    );
  }

  static ScheduleRequest withMoves(ScheduleRequest r, List<ScheduleMove> m) {
    return new ScheduleRequest(r.planId(), m, r.selectedIds(), r.semesterOverrides(), r.allowSameSemesterHalves(), r.timetable());
  }

  private record State(Map<String, ScheduleMove> moves, int extra, double cost) {}

  // Rank once on enqueue, comparing only the sparse set of edits.
  private static State rank(Trial trial, Map<String, ScheduleMove> moves) {
    int extra = trial.moves.size();
    double cost = 0;
    for (var m : moves.values()) {
      var initial = trial.moves.get(m.courseId());
      if (initial == null) extra++;
      else if (initial.equals(m)) extra--;
      var c = trial.graph.courses.get(m.courseId());
      int target = Integer.parseInt(m.semester());
      int nearest = 8;
      for (int sem : AnalysisService.semesters(c.semester())) nearest = Math.min(nearest, Math.abs(target - sem));
      if (nearest < 8) cost += nearest;
      if (!c.period().equals("UNKNOWN") && !m.period().equals("UNKNOWN") && !m.period().equals(c.period())) cost += .5;
    }
    return new State(moves, extra, cost);
  }

  private static int countErrors(List<Conflict> c) {
    return (int) c
      .stream()
      .filter(x -> x.severity().equals("ERROR"))
      .count();
  }
}
