package cn.edu.curriculum;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public final class Model {

  private Model() {}

  public record Plan(String id, String name, String major, String versionLabel, String source, BigDecimal graduationCredits, String directionRule) {}

  public record Course(
    String id,
    String planId,
    String code,
    String name,
    BigDecimal credits,
    String semester,
    String period,
    String selectionGroup,
    String module,
    boolean included,
    Integer creditSemester,
    String source,
    int sourcePage,
    String note
  ) {
    Course withTiming(String term, String part, Integer allocation) {
      return new Course(id, planId, code, name, credits, term, part, selectionGroup, module, included, allocation, source, sourcePage, note);
    }
  }

  public record Prerequisite(
    String id,
    String planId,
    String fromId,
    String toId,
    String fromName,
    String toName,
    String source,
    int sourcePage,
    String note,
    boolean enabled
  ) {}

  public record Mapping(String id, String oldPlanId, String newPlanId, String oldCourseId, String newCourseId, String note) {}

  public record Workspace(
    List<Plan> plans,
    List<Course> courses,
    List<Prerequisite> prerequisites,
    List<Mapping> mappings,
    List<Correspondence> correspondences
  ) {
    public Workspace {
      correspondences = correspondences == null ? List.of() : correspondences;
    }

    public Workspace(List<Plan> p, List<Course> c, List<Prerequisite> e, List<Mapping> m) {
      this(p, c, e, m, List.of());
    }
  }

  public record Correspondence(
    String id,
    String oldPlanId,
    String newPlanId,
    String type,
    List<String> oldCourseIds,
    List<String> newCourseIds,
    String status,
    String confidence,
    String evidence,
    String note
  ) {}

  public record Candidate(String oldCourseId, String newCourseId, String confidence, String reason) {}

  public record Change(
    String id,
    String status,
    Course oldCourse,
    Course newCourse,
    List<String> changes,
    String note,
    List<Course> oldCourses,
    List<Course> newCourses,
    String correspondenceType,
    String provenance,
    String confidence,
    String evidence
  ) {
    public Change(String id, String status, Course a, Course b, List<String> changes, String note) {
      this(
        id,
        status,
        a,
        b,
        changes,
        note,
        a == null ? List.of() : List.of(a),
        b == null ? List.of() : List.of(b),
        status.equals("PENDING") ? "PENDING" : a == null ? "ADDED" : b == null ? "REMOVED" : "EQUIVALENT",
        status.equals("PENDING") ? "PENDING" : "CONFIRMED",
        "",
        note
      );
    }
  }

  public record Conflict(
    String id,
    String planId,
    String kind,
    String severity,
    String fromId,
    String toId,
    String message,
    String source,
    int sourcePage
  ) {}

  public record SemesterCredit(int semester, BigDecimal credits, List<String> courseIds) {}

  public record Coverage(int courses, int linkedCourses, int boundEdges, int unresolved) {}

  public record CreditSummary(
    String planId,
    List<SemesterCredit> semesters,
    BigDecimal total,
    List<String> unallocatedIds,
    List<String> excludedIds,
    List<String> unselectedIds,
    List<String> warnings
  ) {}

  public record AnalysisRequest(
    String oldPlanId,
    String newPlanId,
    List<String> oldSelectedIds,
    List<String> newSelectedIds,
    Map<String, Integer> semesterOverrides,
    boolean allowSameSemesterHalves
  ) {}

  public record Analysis(
    List<Change> changes,
    List<Candidate> candidates,
    List<Conflict> oldConflicts,
    List<Conflict> newConflicts,
    CreditSummary oldCredits,
    CreditSummary newCredits,
    int unresolvedOld,
    int unresolvedNew,
    List<String> rules,
    Coverage oldCoverage,
    Coverage newCoverage
  ) {}

  public record ImpactNode(
    String courseId,
    String name,
    String planId,
    int distance,
    List<String> pathIds,
    List<String> pathNames,
    String reason,
    boolean orderConflict
  ) {}

  public record Impact(String courseId, String changeStatus, List<ImpactNode> oldImpact, List<ImpactNode> newImpact, List<String> notes) {}

  public record ScheduleMove(String courseId, String semester, String period) {}

  public record ScheduleRequest(
    String planId,
    List<ScheduleMove> moves,
    List<String> selectedIds,
    Map<String, Integer> semesterOverrides,
    boolean allowSameSemesterHalves,
    List<TimetableEntry> timetable
  ) {
    public ScheduleRequest {
      moves = moves == null ? List.of() : moves;
      selectedIds = selectedIds == null ? List.of() : selectedIds;
      semesterOverrides = semesterOverrides == null ? Map.of() : semesterOverrides;
      timetable = timetable == null ? List.of() : timetable;
    }

    public ScheduleRequest(String p, List<ScheduleMove> m, List<String> s, Map<String, Integer> o, boolean a) {
      this(p, m, s, o, a, List.of());
    }
  }

  public record TimetableEntry(
    String id,
    String courseId,
    String kind,
    Integer semester,
    String period,
    Integer weekFrom,
    Integer weekTo,
    String weekPattern,
    Integer dayOfWeek,
    Integer sectionFrom,
    Integer sectionTo,
    String note
  ) {}

  public record TimeWarning(
    String id,
    String kind,
    String courseId,
    String requiredCourseId,
    int semester,
    String message,
    String evidence,
    boolean blocking
  ) {}

  public record SchedulePreview(
    List<Course> courses,
    List<Conflict> beforeConflicts,
    List<Conflict> afterConflicts,
    List<Conflict> introduced,
    List<Conflict> resolved,
    CreditSummary beforeCredits,
    CreditSummary afterCredits,
    List<ImpactNode> affected,
    int unresolved,
    List<TimeWarning> beforeTimeWarnings,
    List<TimeWarning> timeWarnings,
    Coverage coverage,
    String planVersion
  ) {}

  public record Scenario(String id, String name, String planId, String payload, String createdAt) {}

  public record SaveScenario(String name, ScheduleRequest request) {}

  public record PlacementRequest(ScheduleRequest request, String courseId) {}

  public record Placement(String semester, String period, String state, List<Conflict> problems, List<TimeWarning> reminders, List<String> reasons) {}

  public record Preflight(String courseId, List<Placement> placements, String scope, int checkedEdges) {}

  public record RepairRequest(ScheduleRequest request, String courseId, boolean keepSelectedMove, int maxExtraCourses) {}

  public record RepairSuggestion(
    String id,
    List<ScheduleMove> moves,
    int additionalCourses,
    int movedCourses,
    double displacement,
    int remainingErrors,
    int reviewCount,
    int reminderCount,
    String explanation
  ) {}

  public record Repairs(List<RepairSuggestion> suggestions, int evaluated, int limit, String scope) {}

  public record CompareRequest(
    String planId,
    List<String> scenarioIds,
    List<String> selectedIds,
    Map<String, Integer> semesterOverrides,
    boolean allowSameSemesterHalves,
    List<TimetableEntry> timetable
  ) {}

  public record ScenarioMetrics(
    String id,
    String name,
    int movedCourses,
    int introducedErrors,
    int resolvedErrors,
    int reviewCount,
    int reminderCount,
    BigDecimal maximumCredits,
    double creditDeviation,
    List<SemesterCredit> semesters,
    int unallocatedCount,
    List<Conflict> problems,
    List<ScheduleMove> moves
  ) {}

  public record Comparison(
    List<ScenarioMetrics> scenarios,
    List<String> rules,
    String dataFingerprint,
    List<String> selectedIds,
    List<TimetableEntry> timetable,
    Coverage coverage
  ) {}
}
