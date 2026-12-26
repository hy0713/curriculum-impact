package cn.edu.curriculum;

import static cn.edu.curriculum.CatalogService.require;
import static cn.edu.curriculum.Model.*;

import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class TimetableService {

  public void validate(Map<String, Course> courses, ScheduleRequest r) {
    Set<String> ids = new HashSet<>();
    for (TimetableEntry t : r.timetable()) {
      require(t != null, "时间记录不能为空");
      require(t.id() != null && t.id().matches("[A-Za-z0-9_-]{1,64}") && ids.add(t.id()), "时间记录编号须唯一且格式正确");
      require(courses.containsKey(t.courseId()) && courses.get(t.courseId()).planId().equals(r.planId()), "时间记录课程必须属于当前版本");
      require(t.kind() != null && Set.of("REGULAR", "RETAKE").contains(t.kind()), "时间记录类型须为REGULAR或RETAKE");
      require(t.period() != null && Set.of("FIRST", "SECOND", "FULL", "UNKNOWN").contains(t.period()), "时间段格式不正确");
      require(!t.kind().equals("RETAKE") || (t.semester() != null && t.semester() >= 1 && t.semester() <= 8), "重修须指定第1—8学期");
      require(t.semester() == null || (t.semester() >= 1 && t.semester() <= 8), "学期须为1—8");
      require(t.weekPattern() != null && Set.of("ALL", "ODD", "EVEN").contains(t.weekPattern()), "单双周须为ALL、ODD或EVEN");
      long filled = java.util.stream.Stream.of(t.weekFrom(), t.weekTo(), t.dayOfWeek(), t.sectionFrom(), t.sectionTo())
        .filter(Objects::nonNull)
        .count();
      require(filled == 0 || filled == 5, "精确时间需要完整填写起止周、星期与起止节次；未知则全部留空");
      if (filled == 5) require(
        t.weekFrom() >= 1 &&
          t.weekTo() <= 30 &&
          t.weekFrom() <= t.weekTo() &&
          t.dayOfWeek() >= 1 &&
          t.dayOfWeek() <= 7 &&
          t.sectionFrom() >= 1 &&
          t.sectionTo() <= 16 &&
          t.sectionFrom() <= t.sectionTo(),
        "周次1—30、星期1—7、节次1—16，起点不得晚于终点"
      );
      require(t.note() != null && t.note().length() <= 1000, "时间备注最多1000字");
    }
  }

  public List<TimeWarning> warnings(Map<String, Course> courses, ScheduleRequest r) {
    List<Occurrence> occurrences = new ArrayList<>();
    Set<String> selected = new HashSet<>(r.selectedIds());
    Map<String, List<TimetableEntry>> regular = new HashMap<>();
    Map<String, List<TimetableEntry>> retakes = new LinkedHashMap<>();
    for (var slot : r.timetable()) {
      if (slot.kind().equals("REGULAR")) regular.computeIfAbsent(slot.courseId(), k -> new ArrayList<>()).add(slot);
      else retakes.computeIfAbsent(slot.courseId() + ":" + slot.semester(), k -> new ArrayList<>()).add(slot);
    }
    if (retakes.isEmpty() && selected.isEmpty()) return List.of();
    for (Course c : courses.values())
      if (c.planId().equals(r.planId()) && (c.selectionGroup().equals("REQUIRED") || selected.contains(c.id()))) {
        boolean mandatory = c.selectionGroup().equals("REQUIRED") || c.selectionGroup().startsWith("DIR_");
        List<Integer> semesters = AnalysisService.semesters(c.semester());
        List<TimetableEntry> times = regular.getOrDefault(c.id(), List.of());
        for (int sem : semesters)
          occurrences.add(new Occurrence("regular:" + c.id() + ":" + sem, c, sem, c.period(), !mandatory, false, times, semesters.size() != 1));
      }

    retakes.forEach((key, times) -> {
      var t = times.get(0);
      String period = times.stream().map(TimetableEntry::period).distinct().count() == 1 ? t.period() : "FULL";
      occurrences.add(new Occurrence("retake:" + key, courses.get(t.courseId()), t.semester(), period, true, true, times, false));
    });
    List<TimeWarning> out = new ArrayList<>();
    var required = occurrences
      .stream()
      .filter(o -> !o.soft())
      .collect(Collectors.groupingBy(Occurrence::semester));
    for (Occurrence a : occurrences)
      if (a.soft()) for (Occurrence b : required.getOrDefault(a.semester(), List.of())) {
        if (a.course().id().equals(b.course().id())) continue;
        TimetableEntry[] overlap = null;
        for (TimetableEntry x : a.slots())
          for (TimetableEntry y : b.slots()) if (precise(x) && precise(y) && overlap(x, y)) overlap = new TimetableEntry[] { x, y };
        String id = a.key() + ":" + b.key();
        String who = a.retake() ? "重修课" : "选修课";
        if (overlap != null) {
          boolean conditional = a.uncertain() || b.uncertain();
          out.add(
            new TimeWarning(
              id,
              conditional ? "POSSIBLE_OVERLAP" : "EXACT_OVERLAP",
              a.course().id(),
              b.course().id(),
              a.semester(),
              (conditional ? "若均安排在第" + a.semester() + "学期，" : "第" + a.semester() + "学期，") +
                who + "“" + a.course().name() + "”与必修“" + b.course().name() + "”的已录入周次、星期和节次重叠，仅提醒，不强制修改。",
              (conditional ? "实际开课学期未确定，按区间提示可能重叠。" : "") + describe(overlap[0]) + "；" + describe(overlap[1]),
              false
            )
          );
        } else {
          boolean fullData =
            !a.slots().isEmpty() &&
            !b.slots().isEmpty() &&
            a.slots().stream().allMatch(TimetableService::precise) &&
            b.slots().stream().allMatch(TimetableService::precise);
          boolean disjoint =
            (a.period().equals("FIRST") && b.period().equals("SECOND")) || (a.period().equals("SECOND") && b.period().equals("FIRST"));
          if (!fullData && !disjoint) out.add(
            new TimeWarning(
              id,
              "POSSIBLE_OVERLAP",
              a.course().id(),
              b.course().id(),
              a.semester(),
              who +
                "“" +
                a.course().name() +
                "”与必修“" +
                b.course().name() +
                "”处于相同或未明确区分的学期时间段，可能重叠；缺少完整周次/星期/节次，不能认定精确撞课。",
              "第" + a.semester() + "学期，仅依据开课学期与上下半学期" + (a.uncertain() || b.uncertain() ? "；其中有课程仅给出学期区间" : "") + "。提示可保留，不影响保存。",
              false
            )
          );
        }
      }
    return out;
  }

  static boolean precise(TimetableEntry t) {
    return t.weekFrom() != null && t.weekTo() != null && t.dayOfWeek() != null && t.sectionFrom() != null && t.sectionTo() != null;
  }

  static boolean overlap(TimetableEntry a, TimetableEntry b) {
    if (!a.dayOfWeek().equals(b.dayOfWeek()) || a.sectionTo() < b.sectionFrom() || b.sectionTo() < a.sectionFrom()) return false;
    for (int week = Math.max(a.weekFrom(), b.weekFrom()); week <= Math.min(a.weekTo(), b.weekTo()); week++) if (
      inWeek(a, week) && inWeek(b, week)
    ) return true;
    return false;
  }

  private static boolean inWeek(TimetableEntry t, int week) {
    return t.weekPattern().equals("ALL") || (t.weekPattern().equals("ODD") && week % 2 == 1) || (t.weekPattern().equals("EVEN") && week % 2 == 0);
  }

  private static String describe(TimetableEntry t) {
    return (
      "第" +
      t.weekFrom() +
      "—" +
      t.weekTo() +
      "周（" +
      switch (t.weekPattern()) {
        case "ODD" -> "单周";
        case "EVEN" -> "双周";
        default -> "每周";
      } +
      "），星期" +
      t.dayOfWeek() +
      "第" +
      t.sectionFrom() +
      "—" +
      t.sectionTo() +
      "节"
    );
  }

  private record Occurrence(
    String key,
    Course course,
    int semester,
    String period,
    boolean soft,
    boolean retake,
    List<TimetableEntry> slots,
    boolean uncertain
  ) {}
}
